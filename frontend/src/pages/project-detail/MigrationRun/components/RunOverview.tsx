import { Link } from 'react-router'
import { CheckCircleOutlined, DownloadOutlined, DownOutlined } from '@ant-design/icons'
import { Button, Dropdown, Flex, Popconfirm } from 'antd'

import { getAiMigrationArtifactDownloadUrl } from '@/api/project/ai-migration'
import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask, ProjectTaskStatus } from '@/types/project/task'
import { getTaskStatusPresentation } from '@/utils/display'

import { projectAssessmentPath } from '../../projectView'
import { findMigrationArtifact, isActiveMigration } from '../runs'
import { RunElapsed } from './RunActivity'

import styles from '../index.module.scss'

export default function RunOverview({
  run,
  task,
  status,
  activeSourceId,
  diffAvailable,
  resultAvailable,
  onEdit,
  onCancel,
  cancelling
}: {
  run: AiMigrationRun
  task?: ProjectTask | null
  status: ProjectTaskStatus
  activeSourceId?: string
  diffAvailable: boolean
  resultAvailable: boolean
  onEdit?: () => void
  onCancel?: () => void
  cancelling?: boolean
}) {
  const ready = status === 'SUCCEEDED' && run.status === 'SUCCEEDED'
  const currentResult = ready && run.sourceRevisionId === activeSourceId
  const active = isActiveMigration(status)
  const presentation = getTaskStatusPresentation(status, {
    labels: { RUNNING: '迁移中', SUCCEEDED: '迁移完成' }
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
        {active ? null : (
          <h3 aria-live="polite" data-status={presentation.color}>
            {ready ? <CheckCircleOutlined aria-hidden /> : null}
            {status === 'SUCCEEDED' && !ready ? '正在同步运行结果' : presentation.label}
          </h3>
        )}
        {ready ? <span>{counts}</span> : null}
        <RunElapsed active={active} startedAt={task?.startedAt} finishedAt={task?.finishedAt} />
        {run.sourceRevisionId && activeSourceId !== run.sourceRevisionId ? (
          <span className={styles.historical}>历史源码</span>
        ) : null}
      </div>
      <Flex align="center" gap={8} wrap>
        {onCancel ? (
          <Popconfirm
            title="中断本次迁移？"
            okText="确认中断"
            cancelText="继续运行"
            onConfirm={onCancel}
          >
            <Button danger loading={cancelling} aria-label={cancelling ? '正在取消' : '中断迁移'}>
              {cancelling ? '正在取消' : '中断迁移'}
            </Button>
          </Popconfirm>
        ) : null}
        {run.reportId ? (
          <Link to={projectAssessmentPath(run.projectId, { reportId: run.reportId })}>
            查看输入报告
          </Link>
        ) : currentResult ? (
          <Link to={projectAssessmentPath(run.projectId)}>查看当前评估</Link>
        ) : null}
        {currentResult ? (
          <Link to={projectAssessmentPath(run.projectId, 'regenerate')}>重新生成评估</Link>
        ) : null}
        {onEdit ? <Button onClick={onEdit}>编辑修复结果</Button> : null}
        <Dropdown
          disabled={!canDownload}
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
          <Button
            disabled={!canDownload}
            size={active ? 'small' : 'middle'}
            icon={<DownloadOutlined aria-hidden />}
          >
            下载产物 <DownOutlined aria-hidden />
          </Button>
        </Dropdown>
      </Flex>
    </header>
  )
}
