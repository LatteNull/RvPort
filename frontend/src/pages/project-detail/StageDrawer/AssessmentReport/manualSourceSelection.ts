import type {
  AssessmentSourceContext,
  ManualReviewItemRequest
} from '@/types/project/assessment-review'

import type { SourceSelection } from './components/AssessmentSourceEditor'

export interface ManualSelectionSnapshot {
  scope: string
  path: string
  code: string
  body: Pick<ManualReviewItemRequest, 'expectedVersion' | 'fileKey' | 'sourceContentHash' | 'range'>
}

/** Monaco 返回的是当前分段的 UTF-16 坐标，提交前映射到固定文件的绝对行号。 */
export function manualSourceSelection(
  context: AssessmentSourceContext,
  selection: SourceSelection | undefined,
  version: number,
  scope: string
): ManualSelectionSnapshot | undefined {
  if (
    context.startLine === undefined ||
    !Number.isSafeInteger(context.startLine) ||
    context.startLine < 1 ||
    !context.contextAvailable ||
    !context.fileKey ||
    !context.contentHash?.trim() ||
    !selection ||
    !Number.isSafeInteger(version) ||
    version < 0
  )
    return
  const { line, startColumn } = selection
  const endLine = selection.endLine ?? line
  const endColumn = selection.endColumn
  if (
    ![line, startColumn, endLine, endColumn].every(Number.isSafeInteger) ||
    line < 1 ||
    endLine < line ||
    endLine > context.lines.length ||
    endLine - line + 1 > 1000 ||
    endColumn === undefined
  )
    return
  const start = context.lines[line - 1]?.text
  const end = context.lines[endLine - 1]?.text
  if (
    start === undefined ||
    end === undefined ||
    startColumn < 1 ||
    startColumn > start.length + 1 ||
    endColumn < 1 ||
    endColumn > end.length + 1 ||
    (line === endLine && endColumn <= startColumn)
  )
    return
  const splitsPair = (value: string, column: number) =>
    column > 1 &&
    column <= value.length &&
    /[\uD800-\uDBFF]/.test(value[column - 2]) &&
    /[\uDC00-\uDFFF]/.test(value[column - 1])
  if (splitsPair(start, startColumn) || splitsPair(end, endColumn)) return
  const code = context.lines
    .slice(line - 1, endLine)
    .map(({ text }, i, lines) =>
      text.slice(i === 0 ? startColumn - 1 : 0, i === lines.length - 1 ? endColumn - 1 : undefined)
    )
    .join('\n')
  if (
    !code.trim() ||
    code !== selection.code ||
    code.length > 128 * 1024 ||
    new TextEncoder().encode(code).length > 128 * 1024
  )
    return
  return {
    scope,
    path: context.path,
    code,
    body: {
      expectedVersion: version,
      fileKey: context.fileKey,
      sourceContentHash: context.contentHash,
      range: {
        startLine: context.startLine + line - 1,
        startColumn,
        endLine: context.startLine + endLine - 1,
        endColumn
      }
    }
  }
}
