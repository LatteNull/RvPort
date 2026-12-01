import { describe, expect, it } from 'vitest'

import { confirmedFix, confirmedItem } from '@/test/assessment-confirmation-fixtures'

import { confirmedReviewItem, currentConfirmedFixList } from './assessmentConfirmation'
describe('server confirmation semantics', () => {
  it('distinguishes a confirmed empty result from an unconfirmed draft', () => {
    expect(
      currentConfirmedFixList(
        confirmedFix({ itemCount: 0, reasonCode: 'CONFIRMED_EMPTY' }),
        'report-1',
        3
      )
    ).toBe(true)
    expect(
      currentConfirmedFixList(confirmedFix({ available: false, reasonCode: 'UNCONFIRMED' }))
    ).toBe(false)
  })
  it.each([
    { available: false },
    { confirmationId: null },
    { reportId: null },
    { draftVersion: null },
    { reasonCode: 'NEEDS_CONFIRMATION' },
    { reasonCode: 'REPORT_CONTEXT_CHANGED' },
    { itemCount: 0 }
  ])('fails closed for invalid qualification %j', (change) =>
    expect(currentConfirmedFixList(confirmedFix(change))).toBe(false)
  )
  it('rejects mismatched reports or versions', () => {
    expect(currentConfirmedFixList(confirmedFix(), 'other', 3)).toBe(false)
    expect(currentConfirmedFixList(confirmedFix(), 'report-1', 4)).toBe(false)
  })
  it.each(['KB_FINDING', 'DEPENDENCY_RESULT', 'FLOATING_POINT_FINDING', 'MEMORY_ORDER_FINDING'])(
    'reads %s from the immutable snake-case snapshot',
    (type) => {
      const row = confirmedItem()
      const item = confirmedReviewItem({
        ...row,
        snapshot: { ...row.snapshot, source_type: type }
      })!
      expect(item.sourceType).toBe(type)
      expect(item.originalSnapshot.evidence).toBe('确认时证据')
      expect(item.startLine).toBe(2)
    }
  )
  it('retains manual and unlocated evidence without looking up a live source', () => {
    const item = confirmedReviewItem(
      confirmedItem({
        snapshot: {
          report_id: 'report-1',
          origin: 'MANUAL',
          title: '人工项',
          manual_details: { description: '人工描述', repairReason: '修复原因' }
        }
      })
    )!
    expect(item.origin).toBe('MANUAL')
    expect(item.relativePath).toBeNull()
    expect(item.manualDetails?.repairReason).toBe('修复原因')
  })
  it('rejects incomplete snapshots', () =>
    expect(confirmedReviewItem(confirmedItem({ snapshot: {} }))).toBeUndefined())
})
