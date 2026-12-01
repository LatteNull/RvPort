import type {
  ReviewListParams,
  SourceContextParams,
  SourceFilesParams
} from '@/types/project/assessment-review'

export const assessmentReviewQueryKeys = {
  tasks: () => ['assessment-review-task'] as const,
  task: (taskId: string) => [...assessmentReviewQueryKeys.tasks(), taskId] as const,
  project: (projectId: string) => ['assessment-review', 'project', projectId] as const,
  readiness: (projectId: string, sourceRevisionId?: string) =>
    [...assessmentReviewQueryKeys.project(projectId), 'readiness', sourceRevisionId] as const,
  preview: (projectId: string, params: ReviewListParams & { sourceRevisionId?: string } = {}) =>
    [...assessmentReviewQueryKeys.project(projectId), 'input-preview', params] as const,
  latest: (projectId: string, sourceRevisionId?: string) =>
    [...assessmentReviewQueryKeys.project(projectId), 'latest', sourceRevisionId] as const,
  reports: () => ['assessment-review', 'report'] as const,
  report: (reportId: string) => [...assessmentReviewQueryKeys.reports(), reportId] as const,
  items: (reportId: string, params: ReviewListParams = {}) =>
    [...assessmentReviewQueryKeys.report(reportId), 'items', params] as const,
  migrationItems: (reportId: string, params: ReviewListParams) =>
    [...assessmentReviewQueryKeys.report(reportId), 'migration-items', params] as const,
  fileItems: (reportId: string, fileKey: string, draftVersion?: number) =>
    [...assessmentReviewQueryKeys.report(reportId), 'file-items', fileKey, draftVersion] as const,
  item: (
    reportId: string,
    itemId: string,
    params: { include?: 'history'; historyPage?: number; historyPageSize?: number } = {}
  ) => [...assessmentReviewQueryKeys.report(reportId), 'item', itemId, params] as const,
  sourceFiles: (reportId: string, params: SourceFilesParams = {}) =>
    [...assessmentReviewQueryKeys.report(reportId), 'source-files', params] as const,
  sourceContext: (reportId: string, fileKey: string, params: SourceContextParams = {}) =>
    [...assessmentReviewQueryKeys.report(reportId), 'source-context', fileKey, params] as const,
  confirmations: (reportId: string, params: { page?: number; pageSize?: number } = {}) =>
    [...assessmentReviewQueryKeys.report(reportId), 'confirmations', params] as const,
  confirmation: (
    reportId: string,
    confirmationId: string,
    params: { page?: number; pageSize?: number; scope?: 'ALL' | 'TO_FIX' } = {}
  ) =>
    [...assessmentReviewQueryKeys.report(reportId), 'confirmation', confirmationId, params] as const
}
