import type { PageResponse } from '@/types'
import type {
  ProjectEvaluationReport,
  ProjectEvaluationReportDownloadFormat,
  ProjectEvaluationReportListParams
} from '@/types/project'

import request from '../request'

export function getProjectEvaluationReports(
  projectId: string,
  params: ProjectEvaluationReportListParams
) {
  return request.get<PageResponse<ProjectEvaluationReport>>(
    `/projects/${projectId}/reports/evaluation`,
    { params }
  )
}

export function getProjectEvaluationReportDownloadUrl(
  reportId: string,
  format: ProjectEvaluationReportDownloadFormat
) {
  return `/api/reports/${reportId}/download?format=${format}`
}

export function getProjectEvaluationReport(reportId: string) {
  return request.get<ProjectEvaluationReport>(`/reports/${reportId}`)
}
