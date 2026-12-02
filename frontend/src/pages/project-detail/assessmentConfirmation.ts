import type {
  ConfirmedReviewItem,
  CurrentFixList,
  ReviewItem
} from '@/types/project/assessment-review'

export function currentConfirmedFixList(
  value: CurrentFixList | undefined,
  reportId?: string,
  version?: number
) {
  return Boolean(
    value?.available &&
    value.reportId &&
    value.confirmationId &&
    Number.isSafeInteger(value.draftVersion) &&
    (value.draftVersion ?? -1) >= 0 &&
    Number.isSafeInteger(value.itemCount) &&
    (reportId === undefined || value.reportId === reportId) &&
    (version === undefined || value.draftVersion === version) &&
    ((value.reasonCode === 'CONFIRMED_WITH_ITEMS' && value.itemCount > 0) ||
      (value.reasonCode === 'CONFIRMED_EMPTY' && value.itemCount === 0))
  )
}

/** 确认快照由数据库原始字段构成，不能以当前草稿或扫描详情替代。 */
export function confirmedReviewItem(
  row: ConfirmedReviewItem
): Omit<ReviewItem, 'hasManualDecision'> | undefined {
  const s = row.snapshot
  if (
    !s ||
    typeof s.title !== 'string' ||
    typeof s.report_id !== 'string' ||
    !['SCANNER', 'MANUAL'].includes(String(s.origin))
  )
    return
  const text = (name: string) => (typeof s[name] === 'string' ? (s[name] as string) : null)
  const number = (name: string) => (typeof s[name] === 'number' ? (s[name] as number) : null)
  const object = (name: string) =>
    s[name] && typeof s[name] === 'object' && !Array.isArray(s[name])
      ? (s[name] as Record<string, unknown>)
      : null
  return {
    id: row.itemId,
    reportId: s.report_id,
    origin: s.origin as ReviewItem['origin'],
    sourceType: text('source_type') as ReviewItem['sourceType'],
    sourceRunId: text('source_run_id'),
    sourceRefId: text('source_ref_id'),
    title: s.title,
    titleEn: text('title_en'),
    fileKey: text('file_key'),
    relativePath: text('relative_path'),
    startLine: number('start_line'),
    startColumn: number('start_column'),
    endLine: number('end_line'),
    endColumn: number('end_column'),
    reviewState: row.reviewState,
    restoreState: text('restore_state') as ReviewItem['restoreState'],
    exclusionReason: text('exclusion_reason'),
    exclusionReasonEn: text('exclusion_reason_en'),
    originalSnapshot: object('original_snapshot') ?? {},
    originalEvidence: object('original_snapshot') ?? {},
    aiReview: object('ai_review'),
    manualDetails: object('manual_details'),
    inheritance: object('inheritance') ?? {},
    sourceContentHash: text('source_content_hash'),
    snippetHash: text('snippet_hash'),
    createdBy: text('created_by') ?? '',
    createdAt: text('created_at') ?? ''
  }
}
