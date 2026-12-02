import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'

import { getAssessmentReviewItems } from '@/api/project/assessment-review'
import type { ReviewItemsResponse, ReviewListParams } from '@/types/project/assessment-review'

import { assessmentReviewQueryKeys as keys } from '../../assessmentReviewQueryKeys'
import type { MigrationReviewState } from './reviewPresentation'

async function readAllItems(reportId: string, params: ReviewListParams, signal: AbortSignal) {
  const pageSize = 200
  const first = await getAssessmentReviewItems(reportId, { ...params, page: 1, pageSize }, signal)
  const items = [...first.items]
  for (let page = 2; page <= Math.ceil(first.total / pageSize); page++) {
    const next = await getAssessmentReviewItems(
      reportId,
      { ...params, page, pageSize, draftVersion: first.draftVersion },
      signal
    )
    if (next.draftVersion !== first.draftVersion) {
      throw new Error('复核草稿已更新，请刷新。')
    }
    items.push(...next.items)
  }
  return { ...first, items }
}

function selectMigrationState(data: ReviewItemsResponse, state: MigrationReviewState) {
  const items = data.items.filter((item) => {
    const migrationState = item.originalSnapshot.migrationState
    return state === 'NOT_MIGRATED'
      ? item.origin === 'SCANNER' && (migrationState == null || migrationState === state)
      : migrationState === state
  })
  const filteredSummary = {
    total: items.length,
    pendingReviewCount: 0,
    toFixCount: 0,
    excludedCount: 0,
    manualCount: 0
  }
  for (const item of items) {
    if (item.reviewState === 'PENDING_REVIEW') filteredSummary.pendingReviewCount++
    if (item.reviewState === 'TO_FIX') filteredSummary.toFixCount++
    if (item.reviewState === 'EXCLUDED') filteredSummary.excludedCount++
    if (item.origin === 'MANUAL') filteredSummary.manualCount++
  }
  return { ...data, items, total: items.length, filteredSummary }
}

export function useFilteredReviewItems(
  reportId: string,
  params: ReviewListParams,
  active: boolean,
  state?: MigrationReviewState
) {
  const { page = 1, pageSize = 10, ...criteria } = params
  const ordinary = useQuery({
    queryKey: keys.items(reportId, params),
    enabled: active && !state,
    queryFn: () => getAssessmentReviewItems(reportId, params)
  })
  // The review API filters other criteria server-side. Read all matching pages only on demand.
  const snapshot = useQuery({
    queryKey: keys.migrationItems(reportId, criteria),
    enabled: active && Boolean(state),
    queryFn: ({ signal }) => readAllItems(reportId, criteria, signal)
  })
  const selected = useMemo(
    () => (state && snapshot.data ? selectMigrationState(snapshot.data, state) : undefined),
    [state, snapshot.data]
  )
  if (!state) return ordinary
  const end = page * pageSize
  const data = selected
    ? {
        ...selected,
        page,
        pageSize,
        hasMore: end < selected.total,
        items: selected.items.slice(end - pageSize, end)
      }
    : undefined
  return { ...snapshot, data }
}
