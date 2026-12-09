import { Link } from 'react-router'

import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask, ProjectTaskStatus } from '@/types/project/task'

import { projectViewPath } from '../../projectView'
import { migrationIssueLink } from '../issues'
import { isActiveMigration } from '../runs'

import styles from '../index.module.scss'

export default function RunOutcome({
  run,
  task,
  status
}: {
  run: AiMigrationRun
  task?: ProjectTask | null
  status: ProjectTaskStatus
}) {
  const issue = status === 'FAILED' ? migrationIssueLink(run.projectId, task?.errorCode) : undefined
  const message = task?.errorMessage
  const reason =
    issue?.text ??
    (message && /[\u3400-\u9fff].* \/ [A-Za-z]/.test(message)
      ? message.split(' / ')[0]
      : message) ??
    (status === 'TIMEOUT'
      ? '执行超时。'
      : status === 'CANCELLED'
        ? '本次运行已中断。'
        : '可展开运行详情查看执行记录。')
  const retry =
    run.status === 'CANCELLED' ||
    status === 'TIMEOUT' ||
    (status === 'FAILED' &&
      task?.status === 'FAILED' &&
      task.errorCode !== 'AI_MIGRATION_NOT_RETRYABLE')

  return (
    <section
      aria-label="迁移结果说明"
      aria-live="polite"
      className={styles.outcome}
      data-cancelled={status === 'CANCELLED' || undefined}
    >
      {status === 'CANCELLED' && isActiveMigration(run.status) ? (
        <p>任务已中断，正在等待运行确认最终结果。</p>
      ) : (
        <p>{reason}</p>
      )}
      {run.status === 'CANCELLED' ? (
        <p>
          中断前的操作可在运行流程中查看，已记录的提交可在版本历史中查看。未发布的改动不会成为项目源码。
          {run.summary?.sourcePublication?.status === 'PUBLISHED' ? '源码已发布。' : null}
          {run.artifacts.length === 0 ? '本次运行没有可下载的制品。' : null}
          重新发起会创建独立运行。
        </p>
      ) : null}
      {issue ? (
        <Link to={issue.to}>{issue.label}</Link>
      ) : retry ? (
        <Link to={projectViewPath(run.projectId, 'workflow', 'manual')}>重新发起迁移</Link>
      ) : null}
    </section>
  )
}
