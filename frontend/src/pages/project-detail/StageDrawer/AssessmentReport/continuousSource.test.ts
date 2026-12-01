import { describe, expect, it } from 'vitest'

import type { AssessmentSourceContext } from '@/types/project/assessment-review'

import { assertSourceChunk, joinSourceChunks, sourceChunkStart } from './continuousSource'
import { manualSourceSelection } from './manualSourceSelection'

function chunk(start: number, end: number): AssessmentSourceContext {
  return {
    fileKey: 'file',
    path: 'main.c',
    sourceRevisionId: 'revision',
    contentHash: 'hash',
    totalLines: 1200,
    contextAvailable: true,
    startLine: start,
    endLine: end,
    lines: Array.from({ length: end - start + 1 }, (_, index) => ({
      lineNumber: start + index,
      text: String(start + index)
    }))
  }
}

describe('continuous fixed source', () => {
  it('keeps absolute lines and half-open columns across a previously paginated boundary', () => {
    const joined = joinSourceChunks(
      chunk(501, 1000),
      new Map([
        [1, chunk(1, 500)],
        [1001, chunk(1001, 1200)]
      ])
    )
    expect(joined.lines).toHaveLength(1200)
    expect(joined.startLine).toBe(1)
    expect(joined.endLine).toBe(1200)
    expect(
      manualSourceSelection(
        joined,
        {
          code: '500\n501',
          line: 500,
          startColumn: 1,
          endLine: 501,
          endColumn: 4
        },
        7,
        'scope'
      )?.body.range
    ).toEqual({ startLine: 500, endLine: 501, startColumn: 1, endColumn: 4 })
  })

  it('does not bridge unloaded chunks and rejects a changed or malformed response', () => {
    const anchor = chunk(1, 500)
    expect(joinSourceChunks(anchor, new Map([[1001, chunk(1001, 1200)]]))).toBe(anchor)
    expect(() => assertSourceChunk(anchor, chunk(1001, 1200), 1001)).not.toThrow()
    expect(() =>
      assertSourceChunk(anchor, { ...chunk(501, 1000), contentHash: 'mismatch' }, 501)
    ).toThrow()
    expect(() => assertSourceChunk(anchor, chunk(501, 999), 501)).toThrow()
    expect([1, 500, 501, 1200].map(sourceChunkStart)).toEqual([1, 1, 501, 1001])
  })
})
