import type { AssessmentSourceContext } from '@/types/project/assessment-review'

export const SOURCE_CHUNK_SIZE = 500

export function sourceChunkStart(line: number) {
  return Math.floor((line - 1) / SOURCE_CHUNK_SIZE) * SOURCE_CHUNK_SIZE + 1
}

export function assertSourceChunk(
  reference: AssessmentSourceContext,
  chunk: AssessmentSourceContext,
  start: number
) {
  const end = Math.min(start + SOURCE_CHUNK_SIZE - 1, reference.totalLines ?? 0)
  if (
    !chunk.contextAvailable ||
    !reference.contentHash ||
    chunk.contentHash !== reference.contentHash ||
    chunk.sourceRevisionId !== reference.sourceRevisionId ||
    chunk.fileKey !== reference.fileKey ||
    chunk.totalLines !== reference.totalLines ||
    chunk.startLine !== start ||
    chunk.endLine !== end ||
    chunk.lines.length !== end - start + 1 ||
    chunk.lines.some((line, index) => line.lineNumber !== start + index)
  )
    throw new Error('源码区间与报告固定版本不一致。')
}

export function joinSourceChunks(
  anchor: AssessmentSourceContext,
  chunks: ReadonlyMap<number, AssessmentSourceContext>
): AssessmentSourceContext {
  if (anchor.startLine === undefined || anchor.endLine === undefined || !anchor.lines.length)
    return anchor
  let start = anchor.startLine
  let end = anchor.endLine
  const before: AssessmentSourceContext[] = []
  const after: AssessmentSourceContext[] = []
  for (;;) {
    const chunk = chunks.get(start - SOURCE_CHUNK_SIZE)
    if (!chunk || chunk.startLine === undefined || chunk.endLine !== start - 1) break
    before.push(chunk)
    start = chunk.startLine
  }
  for (;;) {
    const chunk = chunks.get(end + 1)
    if (!chunk || chunk.endLine === undefined || chunk.startLine !== end + 1) break
    after.push(chunk)
    end = chunk.endLine
  }
  if (!before.length && !after.length) return anchor
  return {
    ...anchor,
    startLine: start,
    endLine: end,
    lines: [...before.reverse(), anchor, ...after].flatMap((part) => part.lines)
  }
}
