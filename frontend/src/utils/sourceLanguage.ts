/** 仅启用当前编辑器已注册的语言，其余文件按纯文本阅读。 */
export function sourceLanguage(path: string): string {
  const extension = path.toLowerCase().split('.').pop()
  if (['c', 'h', 'cc', 'hh', 'cpp', 'hpp', 'cxx', 'hxx'].includes(extension ?? '')) return 'cpp'
  if (extension === 'json') return 'json'
  if (['sh', 'bash', 'zsh'].includes(extension ?? '') || path.split('/').pop() === 'configure')
    return 'shell'
  return 'plaintext'
}
