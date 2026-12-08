import { type ReactNode, useContext, useId, useLayoutEffect, useRef, useState } from 'react'
import {
  ClockCircleOutlined,
  EditOutlined,
  ExclamationCircleOutlined,
  FileTextOutlined,
  LoadingOutlined
} from '@ant-design/icons'
import { skipToken, useQuery } from '@tanstack/react-query'
import { Button } from 'antd'

import { workflowPaletteStyle } from '@/theme'

import ActivityJumpButton from '../../components/ActivityJumpButton'
import RunElapsed from '../../components/RunElapsed'
import { projectQueryKeys } from '../../queryKeys'
import {
  groupTaskActivity,
  summarizeTaskActivity,
  type TaskActivityUpdate
} from '../../taskActivity'
import { useActivityFollow } from '../../useActivityFollow'
import { isStageActive } from '../stagePresentation'
import ExecutionHistory, {
  type ExecutionEntry,
  ExecutionFilePreview,
  ExecutionTime
} from './ExecutionHistory'
import { ExecutionLogNavigation, type ExecutionLogSource } from './useExecutionLogView'

import styles from './StageExecution.module.scss'

type ExecutionTask = {
  createdAt?: string | null
  queuedAt?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  message?: string | null
  progress?: number | null
}

interface StageExecutionProps {
  projectId: string
  taskId?: string
  task?: ExecutionTask | null
  status?: string | null
  title?: string
  metadata?: ReactNode
  failure?: { title: string; reason?: ReactNode; action?: ReactNode }
  waitingMessage?: string
  onRefresh?: () => void
  children?: ReactNode
  showLogAction?: boolean
}

export function ExecutionLogAction({
  taskId,
  status,
  stream,
  onRefresh,
  diagnostic
}: ExecutionLogSource) {
  const navigation = useContext(ExecutionLogNavigation)
  const button = useRef<HTMLButtonElement>(null)
  useLayoutEffect(() => {
    if (button.current)
      navigation?.update(button.current, { taskId, status, stream, onRefresh, diagnostic })
  }, [navigation, taskId, status, stream, onRefresh, diagnostic])
  useLayoutEffect(() => {
    const trigger = button.current
    return () => {
      if (trigger) navigation?.update(trigger, null)
    }
  }, [navigation])
  return (
    <Button
      ref={button}
      className={styles.logAction}
      size="small"
      type="link"
      onClick={() => {
        if (button.current)
          navigation?.open(button.current, { taskId, status, stream, onRefresh, diagnostic })
      }}
    >
      {diagnostic ? '查看诊断日志' : '查看原始日志'}
    </Button>
  )
}

function ExecutionTranscript({
  updates,
  fallback
}: {
  updates: ExecutionEntry[]
  fallback: string
}) {
  const previewId = useId()
  const [selectedId, setSelectedId] = useState<ExecutionEntry['id']>()
  const fileTrigger = useRef<HTMLButtonElement>(null)
  const selected = updates.find(({ id }) => id === selectedId)?.detail
  const file = selected?.kind === 'file' ? selected : undefined
  const blocks = groupTaskActivity(updates)

  function renderBlock(block: (typeof blocks)[number]) {
    if (block.kind === 'narration') {
      return (
        <p className={styles.narration} key={block.id}>
          <span>{block.text}</span>
        </p>
      )
    }
    if (block.kind === 'fileOperation') {
      const { operation, path, failed } = block.detail
      const reading = operation === 'read'
      const label = reading ? '读取文件' : '修改文件'
      const Icon = reading ? FileTextOutlined : EditOutlined
      return (
        <div className={styles.fileOperation} key={block.id}>
          <Icon aria-hidden />
          <span>{failed ? label + '失败' : label}</span>
          <code title={path}>{path}</code>
        </div>
      )
    }
    const commands = block.entries.filter(({ detail }) => detail?.kind === 'command').length
    const files = new Set(
      block.entries.flatMap(({ detail }) => (detail?.kind === 'file' ? [detail.path] : []))
    ).size
    const label = [
      commands ? `执行了 ${commands} 条命令` : '',
      files ? `修改了 ${files} 个文件` : ''
    ]
      .filter(Boolean)
      .join('，')
    return (
      <ExecutionHistory
        key={block.id}
        entries={block.entries}
        label={label}
        selectedId={selectedId}
        previewId={previewId}
        onSelectFile={(id, trigger) => {
          fileTrigger.current = trigger
          setSelectedId(id)
        }}
      />
    )
  }

  return (
    <div className={styles.feed} data-preview={Boolean(file)}>
      <div className={styles.transcript} role="log" aria-label="执行过程">
        {blocks.length === 0 && fallback ? <p className={styles.narration}>{fallback}</p> : null}
        {blocks.map(renderBlock)}
      </div>
      {file ? (
        <ExecutionFilePreview
          id={previewId}
          file={file}
          onClose={() => {
            setSelectedId(undefined)
            fileTrigger.current?.focus()
          }}
        />
      ) : null}
    </div>
  )
}

export default function StageExecution({
  projectId,
  taskId,
  task,
  status,
  title,
  metadata,
  failure,
  waitingMessage,
  onRefresh,
  children,
  showLogAction = true
}: StageExecutionProps) {
  const logTaskId = showLogAction ? taskId : undefined
  const { data: activity } = useQuery<TaskActivityUpdate[]>({
    queryKey: projectQueryKeys.taskActivity(projectId, taskId),
    queryFn: skipToken
  })
  const finishedAt = Date.parse(task?.finishedAt ?? '')
  const updates = Number.isFinite(finishedAt)
    ? (activity ?? []).filter(({ date }) => Date.parse(date) <= finishedAt)
    : (activity ?? [])
  const latest = updates.at(-1)
  const active = !failure && (!status || isStageActive(status))
  const fallback = summarizeTaskActivity(task?.message || waitingMessage || '')
  const percent = latest?.progress ?? task?.progress
  const statusLabel =
    status === 'RUNNING' ? '运行中' : status === 'QUEUED' ? '任务排队中' : '等待执行'
  const StatusIcon = status === 'RUNNING' ? LoadingOutlined : ClockCircleOutlined
  const milestones: ExecutionEntry[] = []
  if (task?.createdAt)
    milestones.push({ id: 'submitted', date: task.createdAt, message: '任务已提交' })
  if (task?.queuedAt) milestones.push({ id: 'queued', date: task.queuedAt, message: '任务已排队' })
  if (task?.startedAt)
    milestones.push({ id: 'started', date: task.startedAt, message: '开始执行任务' })

  const migration = children !== undefined
  const sectionRef = useRef<HTMLElement>(null)
  const { position, jumpToLatest } = useActivityFollow(sectionRef, JSON.stringify([latest?.id, latest?.date, fallback, percent]), {
    enabled: active && !migration && Boolean(taskId),
    scrollParent: true,
    taskKey: JSON.stringify([projectId, taskId])
  })
  const progressMessage =
    migration && latest?.message ? summarizeTaskActivity(latest.message) : undefined
  const runningHeader = active && Boolean(title) && !migration
  const showPercent = typeof percent === 'number' && Number.isFinite(percent) &&
    (migration ? percent > 0 : percent >= 0) && percent <= 100

  return (
    <section
      ref={sectionRef}
      aria-label="执行动态"
      className={styles.root}
      data-migration={migration || undefined}
      style={workflowPaletteStyle}
    >
      {title || logTaskId ? (
        <header className={styles.header} data-running={runningHeader || undefined}>
          {title ? <h3>{runningHeader && <StatusIcon aria-hidden />}{title}</h3> : null}
          {runningHeader ? (
            <>
              <RunElapsed startedAt={status === 'RUNNING' ? task?.startedAt : undefined} active />
              <span role="status" className={styles.progress}>
                {status !== 'RUNNING' && <span>{statusLabel}</span>}
                {showPercent && <span>{percent}%</span>}
                <ExecutionTime date={latest?.date} />
              </span>
              {metadata}
            </>
          ) : null}
          {logTaskId ? (
            <ExecutionLogAction
              key={logTaskId}
              taskId={logTaskId}
              status={status}
              onRefresh={onRefresh}
            />
          ) : null}
        </header>
      ) : null}
      {runningHeader ? <h4 className={styles.flowHeading}>运行流程</h4> : metadata}
      <ExecutionHistory
        key={JSON.stringify([projectId, taskId, 'milestones'])}
        entries={milestones}
        label="任务准备"
        initiallyOpen={!active && (!migration || Boolean(failure))}
      />
      {children || (
        <ExecutionTranscript
          key={`${projectId}:${taskId ?? ''}`}
          updates={migration ? [] : updates}
          fallback={
            active && !progressMessage && fallback !== title && fallback !== statusLabel
              ? fallback
              : ''
          }
        />
      )}
      {active && !runningHeader ? (
        <div className={styles.runningStatus} role="status">
          <StatusIcon className={styles.statusIcon} aria-hidden />
          <span>{statusLabel}</span>
          {showPercent ? <span>{percent}%</span> : null}
          {progressMessage ? <span>{progressMessage}</span> : null}
          <ExecutionTime date={latest?.date} />
        </div>
      ) : null}
      {active && !migration && taskId && position !== 'latest' ? (
        <div className={styles.jump}>
          <ActivityJumpButton active onClick={jumpToLatest} />
        </div>
      ) : null}
      {failure ? (
        <div className={styles.failure} role="alert">
          <ExclamationCircleOutlined className={styles.statusIcon} aria-hidden />
          <div className={styles.currentContent}>
            <strong>{failure.title}</strong>
            {failure.reason ? <div className={styles.reason}>{failure.reason}</div> : null}
            {failure.action ? <div className={styles.action}>{failure.action}</div> : null}
          </div>
          <ExecutionTime date={task?.finishedAt} />
        </div>
      ) : null}
    </section>
  )
}
