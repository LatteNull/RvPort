import { type ReactNode, type RefObject, useEffect, useId, useState } from 'react'
import { Link } from 'react-router'
import { ArrowDownOutlined, LoadingOutlined, RightOutlined } from '@ant-design/icons'
import { Alert, Button, Tag, Tooltip } from 'antd'

import type { ProjectWorkflowStageStatus } from '@/types/project'
import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask, ProjectTaskStatus } from '@/types/project/task'
import { formatDateTime, getTaskStatusPresentation } from '@/utils/display'

import { projectViewPath } from '../../projectView'
import { TaskLogPanel } from '../../StageDrawer/components/TaskLogPanel'
import { getStageStatusText, normalizeProjectPipelineStageStatus } from '../../stageStatus'
import { isActiveMigration } from '../runs'
import { useActivityFollow } from '../useActivityFollow'

import styles from '../index.module.scss'

const verificationSteps = [
  { id: 'build', title: '构建验证', action: '前往构建验证' },
  { id: 'test', title: '自动化测试', action: '前往自动化测试' }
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
  initiallyOpen = false,
  children
}: {
  number: number
  title: string
  status?: { label: string; color?: string }
  initiallyOpen?: boolean
  children: ReactNode
}) {
  const bodyId = useId()
  const [expanded, setExpanded] = useState(initiallyOpen)
  return (
    <div className={styles.flowStep}>
      <button
        type="button"
        className={styles.flowStepToggle}
        aria-expanded={expanded}
        aria-controls={bodyId}
        onClick={() => setExpanded(!expanded)}
      >
        <RightOutlined className={styles.flowChevron} aria-hidden />
        <span className={styles.flowStepNumber} aria-hidden>
          {number}
        </span>
        <strong>{title}</strong>
        {status ? (
          <Tag className={styles.flowStatus} color={status.color}>
            {status.label}
          </Tag>
        ) : null}
      </button>
      <div id={bodyId} hidden={!expanded}>
        {children}
      </div>
    </div>
  )
}

export function RunElapsed({
  startedAt,
  finishedAt,
  active
}: {
  startedAt?: string | null
  finishedAt?: string | null
  active: boolean
}) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (!startedAt || !active) return
    const tick = () => setNow(Date.now())
    tick()
    const timer = window.setInterval(tick, 1000)
    return () => window.clearInterval(timer)
  }, [startedAt, active])
  if (!startedAt || (!active && !finishedAt)) return null
  const start = Date.parse(startedAt)
  const end = finishedAt ? Date.parse(finishedAt) : now
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null
  const seconds = Math.max(0, Math.floor((end - start) / 1000))
  const minutes = Math.floor(seconds / 60)
  const duration =
    minutes >= 60
      ? `${Math.floor(minutes / 60)} 小时 ${minutes % 60} 分 ${seconds % 60} 秒`
      : `${minutes} 分 ${seconds % 60} 秒`
  return (
    <span>
      {active ? '已运行' : '耗时'} {duration}
    </span>
  )
}

function ActivityTime({ date }: { date: string }) {
  const formatted = formatDateTime(date)
  return (
    <time dateTime={date} title={formatted}>
      {formatted.split(' ').at(-1)}
    </time>
  )
}

export function RunActivity({
  run,
  task,
  status,
  connected,
  taskUnavailable,
  onRefresh,
  activityRef,
  artifactRevision,
  reviewing,
  showValidationActions,
  workflowStages,
  children
}: {
  run: AiMigrationRun
  task?: ProjectTask | null
  status: ProjectTaskStatus
  connected: boolean
  taskUnavailable: boolean
  onRefresh: () => void
  activityRef: RefObject<HTMLElement | null>
  artifactRevision: string
  reviewing: boolean
  showValidationActions: boolean
  workflowStages?: ProjectWorkflowStageStatus[]
  children?: ReactNode
}) {
  const active = isActiveMigration(status)
  const milestones = [
    { label: '任务已排队', date: task?.queuedAt },
    { label: '开始执行迁移', date: task?.startedAt }
  ]
  const finishedAt = task?.finishedAt
  const message = task?.errorMessage || task?.message
  const liveStatus = status === 'RUNNING' ? '迁移进行中' : '任务排队中'
  const reply = active
    ? undefined
    : status === 'SUCCEEDED'
      ? 'AI 迁移完成'
      : `AI 迁移${getTaskStatusPresentation(status).label}`
  const details =
    message && message !== (active ? liveStatus : reply) && message !== 'AI 迁移任务已创建'
      ? message
      : undefined
  const migrationStatus = getTaskStatusPresentation(status, {
    labels: { SUCCEEDED: run.status === 'SUCCEEDED' ? '已完成' : '同步中' }
  })
  const checks = showValidationActions
    ? verificationSteps.map((step) => ({
        ...step,
        stage: workflowStages?.find((stage) => stage.id === step.id)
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
    showValidationActions,
    artifactRevision
  ])
  const { position, jumpToLatest } = useActivityFollow(activityRef, revision, reviewing)
  return (
    <div className={styles.activityFrame}>
      {children}
      <section
        ref={activityRef}
        aria-labelledby="migration-activity-heading"
        className={styles.activity}
        tabIndex={0}
      >
        <header className={styles.paneHeading}>
          <strong id="migration-activity-heading">运行流程</strong>
          {completed === undefined ? null : (
            <span className={styles.flowProgress}>
              {completed} / {checks.length + 1} 完成
            </span>
          )}
        </header>
        <RunFlowStep number={1} title="AI 迁移" status={migrationStatus} initiallyOpen>
          <ol className={styles.activityTimeline} aria-label="迁移执行记录" aria-live="polite">
            <TaskMessage date={task?.createdAt ?? run.createdAt}>
              <p>发起 AI 迁移</p>
            </TaskMessage>
            {active ? (
              <TaskMessage date={task?.startedAt ?? task?.queuedAt} state="active">
                <div className={styles.liveReply}>
                  <span className={styles.activityStatus} role="status">
                    <LoadingOutlined aria-hidden />
                    {liveStatus}
                  </span>
                  {details ? <p>{details}</p> : null}
                  {milestones.some(({ date }) => date) ? (
                    <details className={styles.liveEvents}>
                      <summary>任务记录</summary>
                      <ul>
                        {milestones.map(({ label, date }) =>
                          date ? (
                            <li className={styles.liveEvent} key={label}>
                              <span>{label}</span>
                              <ActivityTime date={date} />
                            </li>
                          ) : null
                        )}
                      </ul>
                    </details>
                  ) : null}
                </div>
              </TaskMessage>
            ) : (
              milestones.map(({ label, date }) =>
                date ? (
                  <TaskMessage key={label} date={date}>
                    <p>{label}</p>
                  </TaskMessage>
                ) : null
              )
            )}
            {reply ? (
              <TaskMessage date={finishedAt} state={status === 'SUCCEEDED' ? 'success' : 'ended'}>
                <p>{reply}</p>
                {details ? <p className={styles.replyDetail}>{details}</p> : null}
              </TaskMessage>
            ) : null}
          </ol>
          {run.taskId && task ? (
            <div className={styles.logMessage}>
              <TaskLogPanel
                ariaLabel="AI 迁移执行日志"
                className={styles.logs}
                editorClassName={styles.logEditor}
                status={status}
                taskId={run.taskId}
                title="执行日志"
                collapsible
                onTaskCompleted={onRefresh}
              />
            </div>
          ) : null}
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
        {checks.map(({ id, title, action, stage }, index) => (
          <RunFlowStep key={id} number={index + 2} title={title} status={verificationStatus(stage)}>
            <div className={styles.flowStepAction}>
              <small>使用项目当前启用的源码</small>
              <Link
                className={styles.flowActionLink}
                to={projectViewPath(run.projectId, 'workflow', id)}
              >
                {action}
              </Link>
            </div>
          </RunFlowStep>
        ))}
      </section>
      {position !== 'latest' ? (
        <div className={styles.activityJump}>
          <Tooltip title="回到最新">
            <Button
              aria-label="回到最新"
              icon={<ArrowDownOutlined aria-hidden />}
              shape="circle"
              onClick={jumpToLatest}
            />
          </Tooltip>
          {position === 'unread' ? <span role="status">有新记录</span> : null}
        </div>
      ) : null}
    </div>
  )
}

function TaskMessage({
  date,
  state,
  children
}: {
  date?: string | null
  state?: 'active' | 'success' | 'ended'
  children: ReactNode
}) {
  return (
    <li className={styles.timelineEvent} data-state={state}>
      {date ? <ActivityTime date={date} /> : <span aria-hidden />}
      <span className={styles.timelineRail} aria-hidden />
      <div className={styles.timelineBody}>{children}</div>
    </li>
  )
}
