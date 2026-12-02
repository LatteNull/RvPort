import type {
  AssessmentSourceContext,
  AssessmentSourceNode,
  ReviewItemDetail,
  ReviewItemsResponse
} from '@/types/project/assessment-review'

export function createReviewItem(overrides: Partial<ReviewItemDetail> = {}): ReviewItemDetail {
  return {
    id: 'item-1',
    reportId: 'report-1',
    origin: 'SCANNER',
    sourceType: 'KB_FINDING',
    sourceRunId: 'scan',
    sourceRefId: 'ref',
    title: '真实扫描问题',
    titleEn: 'Finding',
    fileKey: 'file-1',
    relativePath: 'src/main.c',
    startLine: 2,
    startColumn: 1,
    endLine: 2,
    endColumn: 4,
    reviewState: 'PENDING_REVIEW',
    restoreState: null,
    exclusionReason: null,
    exclusionReasonEn: null,
    hasManualDecision: false,
    originalSnapshot: { evidence: '原始证据内容' },
    originalEvidence: { evidence: '原始证据内容' },
    aiReview: { verdict: 'INSUFFICIENT_EVIDENCE', reason: '真实 AI 依据' },
    manualDetails: null,
    inheritance: {},
    locations: [],
    sourceContentHash: 'hash',
    snippetHash: null,
    createdBy: 'user',
    createdAt: '2026-11-23T00:00:00Z',
    draftVersion: 3,
    writable: true,
    contextValid: true,
    readOnlyReason: null,
    ...overrides
  }
}
export function createReviewPage(
  overrides: Partial<ReviewItemsResponse> = {}
): ReviewItemsResponse {
  return {
    items: [createReviewItem()],
    page: 1,
    pageSize: 10,
    total: 25,
    hasMore: true,
    draftVersion: 3,
    draftSummary: {
      version: 3,
      total: 25,
      pendingReviewCount: 20,
      toFixCount: 4,
      excludedCount: 1,
      manualCount: 0
    },
    filteredSummary: {
      total: 25,
      pendingReviewCount: 20,
      toFixCount: 4,
      excludedCount: 1,
      manualCount: 0
    },
    writable: true,
    contextValid: true,
    readOnlyReason: null,
    currentConfirmationId: null,
    previousConfirmationId: null,
    confirmationState: 'UNCONFIRMED',
    ...overrides
  }
}
export function createSourceContext(
  overrides: Partial<AssessmentSourceContext> = {}
): AssessmentSourceContext {
  return {
    fileKey: 'file-1',
    path: 'src/main.c',
    sourceRevisionId: 'source-1',
    contentHash: 'hash',
    totalLines: 2,
    contextAvailable: true,
    startLine: 1,
    endLine: 2,
    lines: [
      { lineNumber: 1, text: 'int main() {' },
      { lineNumber: 2, text: 'return 0;' }
    ],
    ...overrides
  }
}
export function createSourceNode(
  overrides: Partial<AssessmentSourceNode> = {}
): AssessmentSourceNode {
  return {
    fileKey: 'file-1',
    path: 'src/main.c',
    name: 'main.c',
    parentKey: null,
    kind: 'FILE',
    contextAvailable: true,
    reasonCode: null,
    findingCount: 1,
    pendingReviewCount: 1,
    toFixCount: 0,
    excludedCount: 0,
    ...overrides
  }
}
