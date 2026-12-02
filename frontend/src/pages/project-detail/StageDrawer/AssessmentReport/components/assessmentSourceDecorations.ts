import type { editor as MonacoEditorApi } from 'monaco-editor'

export interface SourceIssue {
  id: string
  line: number
  sourceZh: string
  status: 'included' | 'review' | 'excluded'
  titleZh: string
}
const statusPriority = { included: 3, review: 2, excluded: 1 }

export function buildIssueBackgroundDecorations(
  issues: SourceIssue[],
  lineCount: number,
  firstLine = 1
): MonacoEditorApi.IModelDeltaDecoration[] {
  return buildIssueDecorations(issues, undefined, lineCount, firstLine).map((decoration) => ({
    range: decoration.range,
    options: { isWholeLine: true, className: decoration.options.className, zIndex: 1 }
  }))
}
export function buildIssueGlyphDecorations(
  issues: SourceIssue[],
  lineCount: number,
  firstLine = 1
): MonacoEditorApi.IModelDeltaDecoration[] {
  const status = new Map<number, SourceIssue['status']>()
  for (const issue of issues) {
    const previous = status.get(issue.line)
    if (!previous || statusPriority[issue.status] > statusPriority[previous])
      status.set(issue.line, issue.status)
  }
  return buildIssueDecorations(issues, undefined, lineCount, firstLine).map((decoration) => ({
    range: decoration.range,
    options: {
      isWholeLine: false,
      glyphMarginClassName: `assessmentIssueGlyph assessmentIssueGlyph-${status.get(decoration.range.startLineNumber + firstLine - 1)}`,
      glyphMarginHoverMessage: decoration.options.glyphMarginHoverMessage
    }
  }))
}
export function buildSelectedIssueDecoration(
  line: number | undefined,
  status: SourceIssue['status'] | undefined,
  lineCount: number,
  firstLine = 1
): MonacoEditorApi.IModelDeltaDecoration[] {
  if (
    !status ||
    line === undefined ||
    !Number.isInteger(line) ||
    line < firstLine ||
    line >= firstLine + lineCount
  )
    return []
  const relativeLine = line - firstLine + 1
  return [
    {
      range: {
        startLineNumber: relativeLine,
        startColumn: 1,
        endLineNumber: relativeLine,
        endColumn: 1
      },
      options: { isWholeLine: true, className: `assessmentSelectedIssueLine-${status}`, zIndex: 2 }
    }
  ]
}

export function buildIssueDecorations(
  issues: SourceIssue[],
  selectedIssueId: string | undefined,
  lineCount: number,
  firstLine = 1
): MonacoEditorApi.IModelDeltaDecoration[] {
  const byLine = new Map<number, SourceIssue[]>()
  for (const issue of issues) {
    if (
      !Number.isInteger(issue.line) ||
      issue.line < firstLine ||
      issue.line >= firstLine + lineCount
    )
      continue
    const line = issue.line - firstLine + 1
    const onLine = byLine.get(line) ?? []
    onLine.push(issue)
    byLine.set(line, onLine)
  }

  return [...byLine].map(([line, onLine]) => {
    const active = onLine.find((issue) => issue.id === selectedIssueId)
    const status = onLine.reduce(
      (highest, issue) =>
        statusPriority[issue.status] > statusPriority[highest] ? issue.status : highest,
      onLine[0].status
    )
    const appearance = active ? 'active' : status
    const hoverMessage = {
      value: onLine
        .map((issue) => `**第 ${line + firstLine - 1} 行 · ${issue.titleZh}**\n\n${issue.sourceZh}`)
        .join('\n\n---\n\n')
    }
    return {
      range: { startLineNumber: line, startColumn: 1, endLineNumber: line, endColumn: 1 },
      options: {
        isWholeLine: true,
        className: `assessmentIssueLine assessmentIssueLine-${appearance}`,
        glyphMarginClassName: `assessmentIssueGlyph assessmentIssueGlyph-${appearance}`,
        hoverMessage,
        glyphMarginHoverMessage: hoverMessage
      }
    }
  })
}
