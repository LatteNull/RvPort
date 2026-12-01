import { describe, expect, it } from 'vitest'

import { createSourceContext } from '@/test/assessment-review-browser-fixtures'

import { manualSourceSelection } from './manualSourceSelection'

const context = createSourceContext({
  startLine: 1001,
  endLine: 1002,
  totalLines: 1201,
  lines: [
    { lineNumber: 1001, text: '  a😀中' },
    { lineNumber: 1002, text: 'tail;  ' }
  ]
})
const selection = { code: '  a😀中\ntail;', line: 1, startColumn: 1, endLine: 2, endColumn: 6 }
describe('fixed-source manual selection', () => {
  it('maps segmented absolute lines and preserves UTF-16 columns, whitespace and exclusive endpoint', () => {
    const snapshot = manualSourceSelection(context, selection, 7, 'scope')!
    expect(snapshot.code).toBe(selection.code)
    expect(snapshot.body).toEqual({
      expectedVersion: 7,
      fileKey: 'file-1',
      sourceContentHash: 'hash',
      range: { startLine: 1001, startColumn: 1, endLine: 1002, endColumn: 6 }
    })
    expect(
      manualSourceSelection(
        context,
        { code: '😀', line: 1, startColumn: 4, endLine: 1, endColumn: 6 },
        7,
        'scope'
      )?.code
    ).toBe('😀')
    expect(
      manualSourceSelection(
        context,
        { code: '中\n', line: 1, startColumn: 6, endLine: 2, endColumn: 1 },
        7,
        'scope'
      )?.code
    ).toBe('中\n')
  })
  it.each([
    undefined,
    { ...selection, line: 0 },
    { ...selection, endLine: 3 },
    { ...selection, startColumn: 0 },
    { ...selection, endColumn: 99 },
    { ...selection, line: 2, endLine: 1 },
    { code: '', line: 1, startColumn: 1, endLine: 1, endColumn: 1 },
    { code: ' ', line: 1, startColumn: 1, endLine: 1, endColumn: 2 },
    { code: 'invented source', line: 1, startColumn: 1, endLine: 1, endColumn: 2 },
    { code: '\ud83d', line: 1, startColumn: 4, endLine: 1, endColumn: 5 },
    { code: '\ude00', line: 1, startColumn: 5, endLine: 1, endColumn: 6 },
    { ...selection, startColumn: 1.5 },
    { ...selection, endColumn: NaN }
  ])('rejects empty, invalid or fabricated selection %j', (value) => {
    expect(manualSourceSelection(context, value, 7, 'scope')).toBeUndefined()
  })
  it.each([
    { contextAvailable: false },
    { contentHash: null },
    { contentHash: '' },
    { startLine: undefined }
  ])('blocks unavailable fixed context %j', (override) => {
    expect(
      manualSourceSelection({ ...context, ...override }, selection, 7, 'scope')
    ).toBeUndefined()
  })
  it('rejects overlarge snippets by UTF-8 byte length', () => {
    const code = '中'.repeat(44000)
    const large = createSourceContext({
      startLine: 1,
      endLine: 1,
      totalLines: 1,
      lines: [{ lineNumber: 1, text: code }]
    })
    expect(
      manualSourceSelection(
        large,
        { code, line: 1, startColumn: 1, endLine: 1, endColumn: code.length + 1 },
        7,
        'scope'
      )
    ).toBeUndefined()
  })
})
