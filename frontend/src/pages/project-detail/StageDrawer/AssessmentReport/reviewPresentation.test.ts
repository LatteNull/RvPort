import { describe, expect, it } from 'vitest'

import { createReviewItem, createSourceContext } from '@/test/assessment-review-browser-fixtures'

import { buildIssueDecorations } from './components/assessmentSourceDecorations'
import {
  fileIssuePageIndices,
  itemSource,
  migrationPresentation,
  reviewLocations,
  sourceReason,
  sourceReviewStatus,
  validSourceContext
} from './reviewPresentation'

describe('fixed report source presentation', () => {
  it('presents migration independently from manual review and tolerates old or unknown states', () => {
    for (const migrationState of [
      'NOT_MIGRATED',
      'MIGRATED',
      'MIGRATION_NO_WORK',
      'MIGRATION_PENDING',
      'MIGRATION_FAILED'
    ]) {
      expect(
        migrationPresentation(createReviewItem({ originalSnapshot: { migrationState } }))?.label
      ).toBeTruthy()
    }
    expect(migrationPresentation(createReviewItem({ originalSnapshot: {} }))).toBeUndefined()
    expect(
      migrationPresentation(createReviewItem({ originalSnapshot: { migrationState: 'FUTURE' } }))
    ).toBeUndefined()
    expect(itemSource(createReviewItem({ sourceType: 'AI_MIGRATION_RESULT' }))).toBe('AI 迁移结果')
  })
  it('shows one source-node status with to-fix priority and its own count', () => {
    expect(sourceReviewStatus({ toFixCount: 2, pendingReviewCount: 8, excludedCount: 3 })).toEqual({
      state: 'TO_FIX',
      count: 2
    })
    expect(sourceReviewStatus({ toFixCount: 0, pendingReviewCount: 8, excludedCount: 3 })).toEqual({
      state: 'PENDING_REVIEW',
      count: 8
    })
    expect(sourceReviewStatus({ toFixCount: 0, pendingReviewCount: 0, excludedCount: 3 })).toEqual({
      state: 'EXCLUDED',
      count: 3
    })
    expect(
      sourceReviewStatus({ toFixCount: 0, pendingReviewCount: 0, excludedCount: 0 })
    ).toBeUndefined()
  })
  it.each([
    { total: 0, current: 0, expected: [] },
    { total: 7, current: 3, expected: [0, 1, 2, 3, 4, 5, 6] },
    { total: 100, current: 0, expected: [0, 1, 2, 3, null, 99] },
    { total: 100, current: 50, expected: [0, null, 49, 50, 51, null, 99] },
    { total: 100, current: 99, expected: [0, null, 96, 97, 98, 99] }
  ])('limits line page buttons for $total problems at $current', ({ total, current, expected }) => {
    expect(fileIssuePageIndices(total, current)).toEqual(expected)
  })
  it('keeps all four scanner origins and manual origin distinct', () => {
    for (const type of [
      'KB_FINDING',
      'DEPENDENCY_RESULT',
      'FLOATING_POINT_FINDING',
      'MEMORY_ORDER_FINDING'
    ] as const)
      expect(itemSource(createReviewItem({ sourceType: type }))).toBeTruthy()
    expect(itemSource(createReviewItem({ origin: 'MANUAL', sourceType: null }))).toBe('人工补充')
  })
  it('keeps unlocated items visible without inventing source coordinates', () => {
    expect(reviewLocations(createReviewItem({ fileKey: null, locations: [] }))).toEqual([])
    expect(reviewLocations(undefined)).toEqual([])
  })
  it('deduplicates locations while retaining multiple files and lines', () => {
    const locations = reviewLocations(
      createReviewItem({
        locations: [
          { fileKey: 'file-1', path: 'src/main.c', startLine: 2 },
          { fileKey: 'other', path: 'other.c', startLine: 700 },
          { fileKey: 0, startLine: 3 }
        ]
      })
    )
    expect(locations.map((location) => [location.fileKey, location.line])).toEqual([
      ['file-1', 2],
      ['other', 700]
    ])
  })
  it.each(['BINARY_FILE', 'INVALID_UTF8', 'FILE_TOO_LARGE', 'SOURCE_CONTENT_CHANGED', 'unknown'])(
    'explains unavailable source %s',
    (code) => expect(sourceReason(code)).toBeTruthy()
  )
  it('accepts empty files and rejects mismatched revision or broken source intervals', () => {
    expect(validSourceContext(createSourceContext(), 'source-1')).toBe(true)
    expect(
      validSourceContext(createSourceContext({ totalLines: 0, endLine: 0, lines: [] }), 'source-1')
    ).toBe(true)
    expect(validSourceContext(createSourceContext(), 'other')).toBe(false)
    expect(
      validSourceContext(
        createSourceContext({ lines: [{ lineNumber: 500, text: 'wrong' }] }),
        'source-1'
      )
    ).toBe(false)
  })
  it('places absolute line 1100 at line 100 in the third source segment', () => {
    const decorations = buildIssueDecorations(
      [{ id: 'i', line: 1100, titleZh: '问题', sourceZh: '依据', status: 'review' }],
      'i',
      201,
      1001
    )
    expect(decorations[0].range.startLineNumber).toBe(100)
    expect(decorations[0].options.hoverMessage).toEqual({ value: '**第 1100 行 · 问题**\n\n依据' })
    expect(
      buildIssueDecorations(
        [{ id: 'x', line: 500, titleZh: '', sourceZh: '', status: 'review' }],
        undefined,
        500,
        501
      )
    ).toEqual([])
  })
})
