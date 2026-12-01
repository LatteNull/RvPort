import { useQuery } from '@tanstack/react-query'
import { Button } from 'antd'

import {
  getProjectEvaluationReport,
  getProjectEvaluationReportDownloadUrl
} from '@/api/project/assessment-report'
import ContentState from '@/components/ContentState'

import { projectQueryKeys } from '../../../queryKeys'
import { TaskLogPanel } from '../../components/TaskLogPanel'
import AssessmentReviewBrowser from './AssessmentReviewBrowser'
import ReportConfirmationHistory from './ReportConfirmationHistory'

import snapshotStyles from '../../components/ConfirmationSnapshot.module.scss'

export default function HistoricalAssessmentReport({
  reportId,
  projectId,
  active
}: {
  reportId: string
  projectId?: string
  active: boolean
}) {
  const report = useQuery({
    queryKey: projectQueryKeys.evaluationReport(reportId),
    queryFn: () => getProjectEvaluationReport(reportId),
    enabled: active
  })
  if (report.isPending) return <ContentState kind="loading" description="正在读取报告记录" />
  if (report.isError || !report.data)
    return (
      <ContentState kind="error" description="报告记录加载失败">
        <Button onClick={() => void report.refetch()}>重新加载</Button>
      </ContentState>
    )
  const data = report.data
  if (projectId && data.projectId && data.projectId !== projectId)
    return <ContentState kind="error" description="此报告不属于当前项目。" />
  if (data.status !== 'SUCCEEDED')
    return (
      <TaskLogPanel
        className=""
        editorClassName=""
        taskId={data.taskId}
        status={data.status}
        title="报告任务日志"
        ariaLabel="报告任务日志"
      />
    )
  return (
    <section aria-label="历史报告只读详情">
      <p>报告 #{data.id.slice(0, 8)} · 只读</p>
      <Button type="link" href={getProjectEvaluationReportDownloadUrl(data.id, 'HTML')}>
        下载 HTML
      </Button>
      <Button type="link" href={getProjectEvaluationReportDownloadUrl(data.id, 'JSON')}>
        下载 JSON
      </Button>
      <ReportConfirmationHistory
        key={`confirmations:${reportId}`}
        reportId={reportId}
        active={active}
      />
      <h3 className={snapshotStyles.heading}>报告草稿 · 只读</h3>
      <AssessmentReviewBrowser
        key={reportId}
        reportId={reportId}
        projectId={projectId}
        sourceRevisionId={data.sourceRevisionId}
        active={active}
        readOnly
      />
    </section>
  )
}
