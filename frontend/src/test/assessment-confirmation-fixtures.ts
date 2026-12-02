import type {
  ConfirmedReviewItem,
  CurrentFixList,
  FixListConfirmationDetail
} from '@/types/project/assessment-review'
export const confirmedFix = (overrides: Partial<CurrentFixList> = {}): CurrentFixList => ({
  available: true,
  reportId: 'report-1',
  confirmationId: 'confirmation-1',
  draftVersion: 3,
  itemCount: 1,
  reasonCode: 'CONFIRMED_WITH_ITEMS',
  ...overrides
})
export const confirmedItem = (
  overrides: Partial<ConfirmedReviewItem> = {}
): ConfirmedReviewItem => ({
  itemId: 'item-1',
  reviewState: 'TO_FIX',
  snapshot: {
    id: 'item-1',
    report_id: 'report-1',
    origin: 'SCANNER',
    source_type: 'KB_FINDING',
    title: '确认快照问题',
    relative_path: 'src/main.c',
    start_line: 2,
    original_snapshot: { evidence: '确认时证据' },
    ai_review: { reason: '确认时 AI 依据' },
    manual_details: null,
    inheritance: {},
    created_at: '2026-11-23T00:00:00Z'
  },
  ...overrides
})
export const confirmationDetail = (
  overrides: Partial<FixListConfirmationDetail> = {}
): FixListConfirmationDetail => ({
  id: 'confirmation-1',
  confirmationId: 'confirmation-1',
  reportId: 'report-1',
  draftVersion: 3,
  itemCount: 1,
  reviewedItemCount: 1,
  confirmedAt: '2026-11-23T00:00:00Z',
  confirmedBy: 'reviewer',
  htmlArtifactId: 'html',
  jsonArtifactId: 'json',
  excludedCount: 0,
  pendingReviewCount: 0,
  confirmationState: 'CONFIRMED_WITH_ITEMS',
  availableForCurrentWorkflow: true,
  items: [confirmedItem()],
  page: 1,
  pageSize: 20,
  total: 1,
  hasMore: false,
  ...overrides
})
