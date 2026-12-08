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

/** 下载的是固定报告文件，只将其中的迁移摘要交给查询缓存。 */
export async function getReportMigrationSummary(
  projectId: string,
  reportId: string,
  signal: AbortSignal
) {
  const response = await fetch(getProjectEvaluationReportDownloadUrl(reportId, 'JSON'), { signal })
  if (!response.ok) throw new Error('报告文件读取失败')
  const document = await response.json()
  if (document.reportId !== reportId || document.projectId !== projectId)
    throw new Error('报告身份不匹配')
  const result = document.migrationResult
  if (!result?.available) return null
  if (typeof result.runId !== 'string' || !result.runId) throw new Error('缺少迁移运行标识')
  const count = (value: unknown) =>
    typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 ? value : undefined
  return {
    runId: result.runId as string,
    itemCount: count(result.itemCount),
    doneCount: count(result.doneCount),
    pendingCount: count(result.pendingCount)
  }
}
