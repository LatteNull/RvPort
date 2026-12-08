import { Link } from 'react-router'
import {
  CheckCircleOutlined,
  DownloadOutlined,
  DownOutlined,
  LoadingOutlined
} from '@ant-design/icons'
import { Button, Dropdown, Flex, Popconfirm } from 'antd'
import type { ReactNode } from 'react'

import { getAiMigrationArtifactDownloadUrl } from '@/api/project/ai-migration'
import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask, ProjectTaskStatus } from '@/types/project/task'
import { getTaskStatusPresentation } from '@/utils/display'

import RunElapsed from '../../components/RunElapsed'
import { projectAssessmentPath } from '../../projectView'
import { findMigrationArtifact, isActiveMigration } from '../runs'
import MigrationProjectActions from './MigrationProjectActions'

import styles from '../index.module.scss'

export default function RunOverview({
  run,
  task,
  status,
  activeSourceId,
  baselineNotice,
  diffAvailable,
  readOnly,
  resultAvailable,
  onEdit,
  onCancel,
  onRefresh,
  cancelling
}: {
  run: AiMigrationRun
  task?: ProjectTask | null
  status: ProjectTaskStatus
  activeSourceId?: string
  baselineNotice?: ReactNode
  diffAvailable: boolean
  readOnly?: boolean
  resultAvailable: boolean
  onEdit?: () => void
  onCancel?: () => void
  onRefresh: () => void
  cancelling?: boolean
}) {
  const ready = status === 'SUCCEEDED' && run.status === 'SUCCEEDED'
  const currentResult = ready && !readOnly && run.sourceRevisionId === activeSourceId
  const projectionPending = ready && run.summary?.migrationProjectionState === 'PENDING'
  const stopping = status === 'CANCELLED' && isActiveMigration(run.status)
  const active = isActiveMigration(status)
  const presentation = getTaskStatusPresentation(status, {
    labels: {
      PENDING: '等待迁移任务',
      QUEUED: '迁移任务排队中',
      RUNNING: '正在执行 AI 迁移',
      FAILED: 'AI 迁移未完成',
      TIMEOUT: 'AI 迁移超时',
      CANCELLED: stopping ? '正在确认中断结果' : 'AI 迁移已取消',
      SUCCEEDED: 'AI 迁移完成'
    }
  })
  const downloads = (
    [
      { kind: 'diff', label: '下载补丁', available: diffAvailable },
      { kind: 'result', label: '下载逐条结论', available: resultAvailable },
      { kind: 'source', label: '下载完整源码', available: true },
      { kind: 'patch-series', label: '下载补丁序列', available: true }
    ] as const
  ).map(({ kind, label, available }) => ({
    kind,
    label,
    artifact: available ? findMigrationArtifact(run, kind) : undefined
  }))
  const canDownload = ready && downloads.some(({ artifact }) => artifact)
  const counts =
    run.falsePositiveCount > 0 && run.doneCount === 0 && run.pendingCount === 0
      ? `${run.falsePositiveCount} 条均无需迁移`
      : [
          `${run.doneCount} 条已迁移`,
          run.falsePositiveCount > 0 ? `${run.falsePositiveCount} 条无需迁移` : null,
          run.pendingCount > 0 ? `${run.pendingCount} 条待处理` : null
        ]
          .filter(Boolean)
          .join('，')
  return (
    <header className={styles.overview} data-active={active || undefined}>
      <div className={styles.statusLine}>
        <h3 aria-live="polite" data-status={presentation.color}>
          {ready ? <CheckCircleOutlined aria-hidden /> : null}
          {active ? <LoadingOutlined aria-hidden /> : null}
          {status === 'SUCCEEDED' && !ready ? '正在同步运行结果' : presentation.label}
        </h3>
        {ready ? <span>{counts}</span> : null}
        {projectionPending ? (
          <span role="status">
            迁移结论正在回写评估报告{' '}
            <Button type="link" size="small" onClick={onRefresh}>
              刷新状态
            </Button>
          </span>
        ) : null}
        <RunElapsed active={active} startedAt={task?.startedAt} finishedAt={task?.finishedAt} />
        {readOnly || (run.sourceRevisionId && activeSourceId !== run.sourceRevisionId) ? (
          <span className={styles.historical}>
            {run.sourceRevisionId && activeSourceId !== run.sourceRevisionId
              ? '历史源码'
              : '只读结果'}
          </span>
        ) : null}
        {active ? (
          <dl className={styles.runInputs} aria-label="本次迁移输入">
            {run.sourceRevisionId ? (
              <div>
                <dt>源码基线</dt>
                <dd>
                  <code title={run.sourceRevisionId}>{run.sourceRevisionId.slice(0, 8)}</code>
                </dd>
              </div>
            ) : null}
            {run.reportId ? (
              <div>
                <dt>输入报告</dt>
                <dd>
                  <code title={run.reportId}>{run.reportId.slice(0, 8)}</code>
                </dd>
              </div>
            ) : null}
            {run.itemCount > 0 ? (
              <div>
                <dt>本次提交范围</dt>
                <dd>{run.itemCount} 条迁移任务项</dd>
              </div>
            ) : null}
          </dl>
        ) : null}
      </div>
      <Flex align="center" gap={8} wrap>
        {baselineNotice}
        {onCancel ? (
          <Popconfirm
            title="中断本次迁移？"
            description="中断后可查看执行记录和已有版本。未发布的改动不会成为项目源码，重新发起会创建新的运行。"
            okText="确认中断"
            cancelText="继续运行"
            onConfirm={onCancel}
          >
            <Button danger loading={cancelling} aria-label={cancelling ? '正在取消' : '中断迁移'}>
              {cancelling ? '正在取消' : '中断迁移'}
            </Button>
          </Popconfirm>
        ) : null}
        {!active && run.reportId ? (
          <Link to={projectAssessmentPath(run.projectId, { reportId: run.reportId })}>
            查看本次输入报告
          </Link>
        ) : null}
        {ready && !currentResult && !run.reportId ? (
          <Link to={projectAssessmentPath(run.projectId)}>查看当前评估</Link>
        ) : null}
        {currentResult && (
          <MigrationProjectActions
            projectId={run.projectId}
            showAssessment={!run.reportId}
            allowRegenerate={!projectionPending}
          />
        )}
        {onEdit ? <Button onClick={onEdit}>编辑修复结果</Button> : null}
        {canDownload ? (
          <Dropdown
            trigger={['click']}
            menu={{
              items: downloads.map(({ kind, label, artifact }) => ({
                key: kind,
                disabled: !artifact,
                label: artifact ? (
                  <a href={getAiMigrationArtifactDownloadUrl(run.id, kind, artifact.version)}>
                    {label}
                  </a>
                ) : (
                  label
                )
              }))
            }}
          >
            <Button icon={<DownloadOutlined aria-hidden />}>
              下载产物 <DownOutlined aria-hidden />
            </Button>
          </Dropdown>
        ) : null}
      </Flex>
    </header>
  )
}
