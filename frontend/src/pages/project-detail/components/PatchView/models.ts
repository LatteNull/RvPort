export interface PatchLine {
  text: string
  kind: 'context' | 'added' | 'removed' | 'metadata'
  before?: number
  after?: number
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
