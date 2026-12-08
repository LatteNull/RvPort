import hljs from 'highlight.js/lib/common'

import { isMarkdownFile, markdownMetadata } from './markdownFile'

import 'highlight.js/styles/github.css'

const extraGrammars = new Map([
  ['cmake', () => import('highlight.js/lib/languages/cmake')],
  ['dockerfile', () => import('highlight.js/lib/languages/dockerfile')],
  ['powershell', () => import('highlight.js/lib/languages/powershell')],
  ['fortran', () => import('highlight.js/lib/languages/fortran')],
  ['llvm', () => import('highlight.js/lib/languages/llvm')]
])

// 其余扩展名使用 Highlight.js 自带的语言名与别名。
const fileLanguages = new Map<string, string>([
  ['cmakelists.txt', 'cmake'],
  ['gnumakefile', 'makefile'],
  ['makefile', 'makefile'],
  ['configure', 'bash'],
  ['.bashrc', 'bash'],
  ['.zshrc', 'bash'],
  ['.bash_profile', 'bash'],
  ['.profile', 'bash'],
  ['.env', 'ini'],
  ['.gitconfig', 'ini'],
  ['.editorconfig', 'ini'],
  ['gemfile', 'ruby'],
  ['rakefile', 'ruby']
])
const extensions = new Map<string, string>([
  ['h', 'cpp'],
  ['cc', 'cpp'],
  ['cxx', 'cpp'],
  ['hxx', 'cpp'],
  ['hh', 'cpp'],
  ['cjs', 'javascript'],
  ['mjs', 'javascript'],
  ['cts', 'typescript'],
  ['mts', 'typescript'],
  ['jsonc', 'json'],
  ['jsonl', 'json'],
  ['mk', 'makefile'],
  ['patch', 'diff'],
  ['csproj', 'xml'],
  ['svg', 'xml'],
  ['ps1', 'powershell'],
  ['psm1', 'powershell'],
  ['f90', 'fortran'],
  ['ll', 'llvm'],
  ['sh', 'bash']
])

function fileLanguage(path: string) {
  const name = path.split(/[/\\]/).pop()!.toLowerCase()
  if (isMarkdownFile(name)) return 'markdown'
  if (fileLanguages.has(name)) return fileLanguages.get(name)
  if (/^dockerfile(?:\.|$)/.test(name)) return 'dockerfile'
  const dot = name.lastIndexOf('.')
  if (dot < 0) return
  const ext = name.slice(dot + 1)
  return extensions.get(ext) ?? ext
}

function highlight(text: string, language: string) {
  return hljs.highlight(text.replaceAll('\r\n', '\n'), { language, ignoreIllegals: true }).value
}

// Markdown 语法会把围栏整体标成 code。在已标注语言的围栏内使用对应语法，保留原始围栏。
function highlightMarkdown(text: string) {
  // 文件头的 --- 也符合 Markdown 二级标题下划线语法，先隔离 YAML 元数据。
  const metadata = markdownMetadata(text)
  const fences = /^ {0,3}(`{3,}|~{3,})([^\r\n]*)/gm
  const parts: string[] = metadata ? [highlight(metadata, 'yaml')] : []
  let start = metadata.length
  fences.lastIndex = start
  for (let open = fences.exec(text); open; open = fences.exec(text)) {
    const marker = open[1]
    const language = open[2].trim().split(/\s+/, 1)[0]
    let close = fences.exec(text)
    while (close && !(close[1].startsWith(marker) && !close[2].trim())) {
      close = fences.exec(text)
    }
    const end = close?.index ?? text.length
    if (language && hljs.getLanguage(language)) {
      parts.push(highlight(text.slice(start, open.index), 'markdown'))
      parts.push(
        highlight(open[0], 'plaintext'),
        highlight(text.slice(open.index + open[0].length, end), language)
      )
      if (close) parts.push(highlight(close[0], 'plaintext'))
      start = close ? fences.lastIndex : end
    }
    if (!close) break
  }
  parts.push(highlight(text.slice(start), 'markdown'))
  return parts.join('')
}

export async function colorizeLog(text: string, language: string, file?: string) {
  const id = file === undefined ? language : fileLanguage(file)
  if (!id || id === 'plaintext') return
  if (!hljs.getLanguage(id)) {
    const load = extraGrammars.get(id)
    if (!load) return
    const grammar = await load()
    if (!hljs.getLanguage(id)) hljs.registerLanguage(id, grammar.default)
  }
  return hljs.getLanguage(id) === hljs.getLanguage('markdown')
    ? highlightMarkdown(text)
    : highlight(text, id)
}
