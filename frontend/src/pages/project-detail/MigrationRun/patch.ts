import type { AiMigrationResultEntry } from '@/types/project/ai-migration'

export interface PatchLine {
  text: string
  kind: 'context' | 'added' | 'removed' | 'metadata'
  before?: number
  after?: number
}

export interface ReviewFile {
  path: string
  diff?: PatchLine[]
  conclusions: AiMigrationResultEntry[]
}

export function normalizeMigrationPath(value: string) {
  return value
    .replace(/^\.\//, '')
    .split('/')
    .filter((part) => part && part !== '.')
    .join('/')
}

function patchPath(header: string, root: string) {
  const path = decodeGitPath(header.slice(4).split('\t', 1)[0])
  if (path === '/dev/null') return ''
  return normalizeMigrationPath(
    path.replace(/^[ab]\//, '').replace(new RegExp(`^(?:${root}|source/|baseline/)`), '')
  )
}

function decodeGitPath(value: string) {
  if (!value.startsWith('"') || !value.endsWith('"')) return value
  const bytes: number[] = []
  const encoder = new TextEncoder()
  const text = value.slice(1, -1)
  for (let index = 0; index < text.length;) {
    const octal = /^\\([0-7]{3})/.exec(text.slice(index))
    if (octal) {
      bytes.push(parseInt(octal[1], 8))
      index += 4
    } else if (text[index] === '\\' && index + 1 < text.length) {
      const escaped = text[index + 1]
      bytes.push(
        ...encoder.encode(
          ({ t: '\t', n: '\n', r: '\r' } as Record<string, string>)[escaped] ?? escaped
        )
      )
      index += 2
    } else {
      const char = String.fromCodePoint(text.codePointAt(index)!)
      bytes.push(...encoder.encode(char))
      index += char.length
    }
  }
  return new TextDecoder().decode(new Uint8Array(bytes))
}

export function parseMigrationPatch(content: string) {
  const files = new Map<string, PatchLine[]>()
  const lines = content.split(/\r?\n/)
  let complete = true
  let file: PatchLine[] | undefined
  let before = 0
  let after = 0
  let oldRemaining = 0
  let newRemaining = 0
  let binary = false

  for (let index = 0; index < lines.length; index++) {
    const line = lines[index]
    if (binary && !line.startsWith('diff ')) continue
    if (oldRemaining > 0 || newRemaining > 0) {
      const text = line.slice(1)
      if (line.startsWith(' ')) {
        file?.push({ kind: 'context', text, before: before++, after: after++ })
        oldRemaining--
        newRemaining--
      } else if (line.startsWith('-')) {
        file?.push({ kind: 'removed', text, before: before++ })
        oldRemaining--
      } else if (line.startsWith('+')) {
        file?.push({ kind: 'added', text, after: after++ })
        newRemaining--
      } else if (line.startsWith('\\')) {
        file?.push({ kind: 'metadata', text: line })
      } else {
        complete = false
      }
      if (oldRemaining < 0 || newRemaining < 0) complete = false
      continue
    }

    if (line.startsWith('--- ') && lines[index + 1]?.startsWith('+++ ')) {
      // 后端用 baseline/ 和 source/ 比较两个工作副本。按完整相对路径关联结论。
      const path = patchPath(lines[++index], 'source/') || patchPath(line, 'baseline/')
      file = path ? (files.get(path) ?? []) : undefined
      if (file) files.set(path, file)
      else complete = false
    } else if (line === 'GIT binary patch' && file) {
      file.push({ kind: 'metadata', text: '二进制文件有改动' })
      binary = true
    } else if (line.startsWith('Binary files ') || line.startsWith('Symbolic links ')) {
      const path = patchPath(`+++ ${line.match(/ and (.+) differ$/)?.[1] ?? ''}`, 'source/')
      if (path) {
        const text = line.startsWith('Binary') ? '二进制文件有改动' : '符号链接有改动'
        files.set(path, [{ kind: 'metadata', text }])
      } else complete = false
    } else if (file && line.startsWith('@@ ')) {
      const hunk = /^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@/.exec(line)
      if (hunk) {
        before = Number(hunk[1])
        after = Number(hunk[3])
        oldRemaining = Number(hunk[2] ?? 1)
        newRemaining = Number(hunk[4] ?? 1)
        file.push({ kind: 'metadata', text: line })
      } else complete = false
    } else if (file && line.startsWith('\\')) {
      file.push({ kind: 'metadata', text: line })
    } else if (line.startsWith('diff ')) {
      file = undefined
      binary = false
      if (line.startsWith('diff --git ')) {
        const paths = line.slice(11).match(/"(?:\\.|[^"\\])*"|\S+/g)
        // 未加引号的空格路径从两侧共同的 source/ 前缀定位。
        const destination = paths?.length === 2 ? paths[1] : line.match(/ b\/(source\/.+)$/)?.[1]
        const path = destination ? patchPath(`+++ ${destination}`, 'source/') : ''
        if (path) {
          file = []
          files.set(path, file)
        }
      }
      if (index === lines.length - 1 || !lines[index + 1]?.trim()) complete = false
    } else if (
      file &&
      /^(index |old mode |new mode |new file mode |deleted file mode |similarity index |dissimilarity index |rename from |rename to |copy from |copy to )/.test(
        line
      )
    ) {
      if (!line.startsWith('index ')) file.push({ kind: 'metadata', text: line })
    } else if (line.trim()) {
      complete = false
    }
  }
  return {
    files,
    complete:
      complete &&
      oldRemaining === 0 &&
      newRemaining === 0 &&
      [...files.values()].every((diff) => diff.length > 0)
  }
}

export function summarizeMigrationPatch(
  patch: ReturnType<typeof parseMigrationPatch>,
  truncated: boolean
) {
  const verified = patch.complete && !truncated
  const totals = verified ? { added: 0, removed: 0 } : undefined
  const files = Array.from(patch.files, ([path, lines]) => {
    if (!totals || !lines.length) return { path }
    const counts = { added: 0, removed: 0 }
    for (const { kind } of lines) {
      if (kind === 'added' || kind === 'removed') counts[kind]++
    }
    totals.added += counts.added
    totals.removed += counts.removed
    return { path, counts }
  })
  return { files, totals }
}

export function groupMigrationFiles(
  patch: Map<string, PatchLine[]>,
  entries: AiMigrationResultEntry[]
) {
  const files = new Map<string, ReviewFile>()
  const unlinked: AiMigrationResultEntry[] = []
  for (const [path, diff] of patch) files.set(path, { path, diff, conclusions: [] })
  for (const entry of entries) {
    const paths = new Set(entry.files.map(normalizeMigrationPath).filter(Boolean))
    if (paths.size === 0) unlinked.push(entry)
    for (const path of paths) {
      const file = files.get(path) ?? { path, conclusions: [] }
      file.conclusions.push(entry)
      files.set(path, file)
    }
  }
  return { files: [...files.values()].sort((a, b) => a.path.localeCompare(b.path)), unlinked }
}

export function createPatchModels(lines: PatchLine[]) {
  type Side = { text: string[]; lineNumbers: Array<number | undefined> }
  const original: Side = { text: [], lineNumbers: [] }
  const modified: Side = { text: [], lineNumbers: [] }
  let hasCode = false

  for (const { kind, text, before, after } of lines) {
    if (kind !== 'metadata') hasCode = true
    // 补丁只包含变更附近的源码。两侧保留相同的块标记，数字仍使用原文件行号。
    if (kind !== 'added') {
      original.text.push(text)
      original.lineNumbers.push(before)
    }
    if (kind !== 'removed') {
      modified.text.push(text)
      modified.lineNumbers.push(after)
    }
  }

  return {
    hasCode,
    original: { value: original.text.join('\n'), lineNumbers: original.lineNumbers },
    modified: { value: modified.text.join('\n'), lineNumbers: modified.lineNumbers }
  }
}
