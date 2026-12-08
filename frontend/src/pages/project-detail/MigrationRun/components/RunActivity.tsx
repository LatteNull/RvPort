import { type ReactNode, type RefObject, useId, useRef, useState } from 'react'
import { Link } from 'react-router'
import { ArrowRightOutlined, RightOutlined } from '@ant-design/icons'
import { Alert, Button, Tag } from 'antd'

import type { ProjectWorkflowStageStatus } from '@/types/project'
import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask, ProjectTaskStatus } from '@/types/project/task'
import { getTaskStatusPresentation } from '@/utils/display'

import ActivityJumpButton from '../../components/ActivityJumpButton'
import { projectViewPath } from '../../projectView'
import { ExecutionTime } from '../../StageDrawer/components/ExecutionHistory'
import StageExecution, { ExecutionLogAction } from '../../StageDrawer/components/StageExecution'
import { useTaskLogStream } from '../../StageDrawer/hooks/useTaskLogStream'
import { isTerminalTaskLogStatus } from '../../StageDrawer/utils/taskLogStream'
import { getStageStatusText, normalizeProjectPipelineStageStatus } from '../../stageStatus'
import { useActivityFollow } from '../../useActivityFollow'
import { createMigrationActivityReader } from '../migrationActivity'
import { readMigrationTaskSnapshot } from '../migrationSnapshot'
import { isActiveMigration } from '../runs'
import MigrationTurns from './MigrationTurns'
import RunOutcome from './RunOutcome'

import styles from '../index.module.scss'

const verificationSteps = [
  { id: 'build', title: '构建验证' },
  { id: 'test', title: '自动化测试' }
] as const

function verificationStatus(stage?: ProjectWorkflowStageStatus) {
  if (!stage) return undefined
  if (stage.status === 'PENDING' && stage.canStart) return { label: '就绪', color: 'blue' }
  const color = { DONE: 'success', RUNNING: 'processing', BLOCKED: 'warning', PENDING: 'default' }
  return {
    label: getStageStatusText(normalizeProjectPipelineStageStatus(stage.status)),
    color: color[stage.status]
  }
}

function RunFlowStep({
  number,
  title,
  status,
  finishedAt,
  stepRef,
  initiallyOpen = false,
  children
}: {
  number: number
  title: string
  status?: { label: string; color?: string }
  finishedAt?: string | null
  stepRef?: RefObject<HTMLDivElement | null>
  initiallyOpen?: boolean
  children: ReactNode
}) {
  const bodyId = useId()
  const [openOverride, setOpenOverride] = useState<boolean>()
  const expanded = openOverride ?? initiallyOpen
  return (
    <div ref={stepRef} className={styles.flowStep}>
      <button
        type="button"
        className={styles.flowStepToggle}
        aria-expanded={expanded}
        aria-controls={bodyId}
        onClick={() => setOpenOverride(!expanded)}
      >
        <RightOutlined className={styles.flowChevron} aria-hidden />
        <span className={styles.flowStepNumber} aria-hidden>
          {number}.
        </span>
        <strong>{title}</strong>
        {status ? (
          <span className={styles.stepStatus}>
            <ExecutionTime date={finishedAt} />
            <Tag className={styles.flowStatus} color={status.color}>
              {status.label}
            </Tag>
          </span>
        ) : null}
      </button>
      <div id={bodyId} hidden={!expanded}>
        {children}
      </div>
    </div>
  )
}

export function RunActivity({
  id,
  hidden,
  run,
  task,
  status,
  connected,
  taskUnavailable,
  onRefresh,
  activityRef,
  artifactRevision,
  reviewing,
  scrollWithDrawer,
  showValidationStatus,
  workflowStages,
  children
}: {
  run: AiMigrationRun
  task?: ProjectTask | null
  status: ProjectTaskStatus
  connected: boolean
  taskUnavailable: boolean
  onRefresh: () => void
  id?: string
  hidden?: boolean
  activityRef: RefObject<HTMLElement | null>
  artifactRevision: string
  reviewing: boolean
  scrollWithDrawer: boolean
  showValidationStatus: boolean
  workflowStages?: ProjectWorkflowStageStatus[]
  children?: ReactNode
}) {
  const active = isActiveMigration(status)
  const logStatus = task?.status ?? status
  const stream = useTaskLogStream({
    enabled: Boolean(run.taskId && (task || taskUnavailable)),
    terminal: isTerminalTaskLogStatus(logStatus),
    createReader: createMigrationActivityReader,
    readTerminalSnapshot: readMigrationTaskSnapshot,
    taskId: run.taskId ?? undefined,
    onCompleted: onRefresh
  })
  const showFlow = active || status === 'SUCCEEDED'
  const finishedAt = task?.finishedAt
  const finished = status === 'SUCCEEDED'
  const failed = status === 'FAILED' || status === 'TIMEOUT' || status === 'CANCELLED'
  const message = task?.errorMessage || task?.message
  const details =
    message && message !== 'AI 迁移完成' && message !== 'AI 迁移任务已创建' ? message : undefined
  const checks =
    finished && run.status === 'SUCCEEDED'
      ? verificationSteps.map((step) => ({
          ...step,
          stage: showValidationStatus
            ? workflowStages?.find((stage) => stage.id === step.id)
            : undefined
        }))
      : []
  const completed =
    checks.length > 0 && checks.every(({ stage }) => stage)
      ? 1 + checks.filter(({ stage }) => stage?.status === 'DONE').length
      : undefined
  const revision = JSON.stringify([
    status,
    task?.queuedAt,
    task?.startedAt,
    finishedAt,
    details,
    showValidationStatus,
    artifactRevision,
    stream.cursor,
    stream.transcript?.turns.length
  ])
  const stepRef = useRef<HTMLDivElement>(null)
  const { position, jumpToLatest } = useActivityFollow(activityRef, revision, {
    reviewing,
    scrollParent: scrollWithDrawer,
    autoFollow: active || reviewing,
    enabled: !hidden,
    taskKey: run.id,
    endRef: !reviewing && checks.length ? stepRef : undefined
  })
  return (
    <div className={styles.activityFrame} id={id} hidden={hidden}>
      {children}
      <section
        ref={activityRef}
        aria-labelledby="migration-activity-heading"
        className={styles.activity}
        tabIndex={0}
      >
        <header className={styles.paneHeading}>
          <strong id="migration-activity-heading">{showFlow ? '运行流程' : '运行详情'}</strong>
          {completed === undefined ? null : (
            <span className={styles.flowProgress}>
              {completed} / {checks.length + 1} 完成
            </span>
          )}
        </header>
        <RunFlowStep
          number={1}
          stepRef={stepRef}
          title="AI 迁移"
          status={getTaskStatusPresentation(status, { labels: { SUCCEEDED: '已完成' } })}
          finishedAt={finished ? finishedAt : undefined}
          initiallyOpen={!finished}
        >
          <StageExecution
            projectId={run.projectId}
            taskId={run.taskId ?? undefined}
            task={{ ...task, createdAt: task?.createdAt ?? run.createdAt }}
            status={status}
            waitingMessage="正在等待迁移任务输出。"
            failure={
              active || finished
                ? undefined
                : {
                    title:
                      status === 'TIMEOUT'
                        ? 'AI 迁移超时'
                        : status === 'CANCELLED'
                          ? isActiveMigration(run.status)
                            ? '任务已中断'
                            : 'AI 迁移已取消'
                          : 'AI 迁移失败',
                    reason: <RunOutcome run={run} task={task} status={status} />
                  }
            }
            showLogAction={false}
          >
            {stream.transcript?.turns.length ? (
              <MigrationTurns key={run.taskId} turns={stream.transcript.turns} active={active} />
            ) : null}
          </StageExecution>
          {stream.error ? (
            <Alert
              type="warning"
              title="执行日志读取失败"
              action={
                <Button size="small" onClick={stream.retry}>
                  重试
                </Button>
              }
            />
          ) : null}
          {run.taskId && (failed || stream.error || stream.transcript?.incomplete) ? (
            <ExecutionLogAction
              diagnostic
              key={run.taskId}
              stream={stream}
              taskId={run.taskId}
              status={logStatus}
              onRefresh={onRefresh}
            />
          ) : null}
          {finished && details ? <p className={styles.connection}>{details}</p> : null}
          {active && !connected ? (
            <p role="status" className={styles.connection}>
              正在连接任务事件…
            </p>
          ) : null}
          {taskUnavailable ? (
            <Alert
              title="任务详情读取失败"
              type="warning"
              action={
                <Button size="small" onClick={onRefresh}>
                  重试
                </Button>
              }
            />
          ) : null}
        </RunFlowStep>
        {checks.map(({ id, title, stage }, index) => (
          <RunFlowStep
            key={id}
            number={index + 2}
            title={title}
            status={verificationStatus(stage)}
            initiallyOpen={stage?.status === 'RUNNING'}
          >
            <div className={styles.flowStepAction}>
              <small>
                {showValidationStatus ? '使用项目当前启用的源码' : '使用项目当前分析基线'}
              </small>
              <Link
                className={styles.flowActionLink}
                to={projectViewPath(run.projectId, 'workflow', id)}
              >
                {showValidationStatus ? '前往' : '查看项目'}
                {title}
                <ArrowRightOutlined aria-hidden />
              </Link>
            </div>
          </RunFlowStep>
        ))}
      </section>
      {position !== 'latest' ? (
        <div className={styles.activityJump}>
          <ActivityJumpButton active={active} onClick={jumpToLatest} />
        </div>
      ) : null}
    </div>
  )
}
