export function isMarkdownFile(path: string) {
  return /\.(?:md|markdown|mdown|mkd|mkdn|mdwn|mkdown)$/i.test(path)
}

export function markdownMetadata(text: string) {
  if (!/^\uFEFF?---[ \t]*\r?\n/.test(text)) return ''
  const end = /^(?:---|\.\.\.)[ \t]*(?:\r?\n|$)/gm
  end.lastIndex = text.indexOf('\n') + 1
  const match = end.exec(text)
  return match ? text.slice(0, end.lastIndex) : ''
}
