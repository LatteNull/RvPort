import { QueryClient } from '@tanstack/react-query'
import { describe, expect, it } from 'vitest'

import { assessmentReviewQueryKeys as keys } from './assessmentReviewQueryKeys'

describe('assessment review cache ownership', () => {
  it('separates source contexts, versions, filters, pages and source intervals', () => {
    const variants = [
      keys.readiness('p', 's1'),
      keys.readiness('p', 's2'),
      keys.latest('p', 's1'),
      keys.preview('p', { sourceRevisionId: 's1' }),
      keys.preview('p', { sourceRevisionId: 's2' }),
      keys.items('r', { page: 1 }),
      keys.items('r', { page: 2 }),
      keys.items('r', { draftVersion: 1 }),
      keys.items('r', { draftVersion: 2 }),
      keys.items('r', { reviewState: 'EXCLUDED' }),
      keys.fileItems('r', 'f', 1),
      keys.fileItems('r', 'f', 2),
      keys.fileItems('r', 'other', 1),
      keys.sourceFiles('r', { parentKey: 'dir' }),
      keys.sourceFiles('r', { keyword: 'file' }),
      keys.sourceContext('r', 'f', { startLine: 1, endLine: 500 }),
      keys.sourceContext('r', 'f', { startLine: 501, endLine: 1000 }),
      keys.item('r', 'i', { include: 'history', historyPage: 1 }),
      keys.item('r', 'i', { include: 'history', historyPage: 2 }),
      keys.confirmations('r', { page: 1 }),
      keys.confirmations('r', { page: 2 }),
      keys.confirmation('r', 'c', { scope: 'ALL' }),
      keys.confirmation('r', 'c', { scope: 'TO_FIX' })
    ]
    expect(new Set(variants.map((key) => JSON.stringify(key))).size).toBe(variants.length)
  })

  it('invalidates one report without affecting other reports or project readiness', async () => {
    const client = new QueryClient()
    const owned = [
      keys.items('r'),
      keys.item('r', 'i'),
      keys.fileItems('r', 'f', 1),
      keys.sourceFiles('r'),
      keys.sourceContext('r', 'f'),
      keys.confirmations('r'),
      keys.confirmation('r', 'c')
    ]
    const others = [keys.items('other'), keys.readiness('p'), keys.latest('p')]
    for (const key of [...owned, ...others]) client.setQueryData(key, {})
    await client.invalidateQueries({ queryKey: keys.report('r') })
    for (const key of owned) expect(client.getQueryState(key)?.isInvalidated).toBe(true)
    for (const key of others) expect(client.getQueryState(key)?.isInvalidated).toBe(false)
    client.clear()
  })
})
