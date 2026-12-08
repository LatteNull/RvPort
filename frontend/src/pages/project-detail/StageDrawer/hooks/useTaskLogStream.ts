import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'

import { getProjectTaskLogIncrements } from '@/api/project/build-validation'
import {
  getAuthGeneration,
  isAuthGenerationCurrent,
  SessionChangedError,
  subscribeAuthSession
} from '@/store/authSession'
import type {
  ProjectTaskLogCompletedEvent,
  ProjectTaskLogConnectionStatus,
  ProjectTaskLogUpdatedEvent
} from '@/types/project/task-log'

import { projectQueryKeys } from '../../queryKeys'
import {
  appendTaskLogIncrement,
  createTaskLogStreamState,
  type TaskLogStreamState
} from '../utils/taskLogStream'

const RECONNECT_INITIAL_DELAY_MS = 1_000
const RECONNECT_MAX_DELAY_MS = 15_000
const INCREMENT_RETRY_DELAY_MS = 1_500
const INCREMENT_MAX_DELAY_MS = 30_000

function mustRetryManually(error: unknown): error is Error {
  const status = isAxiosError(error) ? error.response?.status : undefined
  return status === 401 || status === 403 || status === 404
}

interface UseTaskLogStreamOptions<T> {
  readTerminalSnapshot?: (taskId: string, signal: AbortSignal) => Promise<T | undefined>
  terminal?: boolean
  createReader?: () => (chunk: string, ended: boolean) => T
  enabled: boolean
  taskId?: string
  onCompleted?: (event: ProjectTaskLogCompletedEvent) => void
}
export interface TaskLogStreamResult extends TaskLogStreamState {
  completed: boolean
  connectionStatus: ProjectTaskLogConnectionStatus
  error: Error | null
  isFetching: boolean
  retry: () => void
}
function initialState<T>() {
  return {
    ...createTaskLogStreamState(),
    transcript: undefined as T | undefined,
    completed: false,
    connectionStatus: 'idle' as ProjectTaskLogConnectionStatus,
    error: null as Error | null,
    isFetching: false
  }
}
function parseEvent<T>(event: Event): T | null {
  try {
    return JSON.parse((event as MessageEvent<string>).data) as T
  } catch {
    return null
  }
}

export function useTaskLogStream<T = never>({
  terminal = false,
  readTerminalSnapshot,
  createReader,
  enabled,
  taskId,
  onCompleted
}: UseTaskLogStreamOptions<T>): TaskLogStreamResult & { transcript?: T } {
  const generation = useSyncExternalStore(
    subscribeAuthSession,
    getAuthGeneration,
    getAuthGeneration
  )
  const [session, setSession] = useState(() => ({ generation, taskId, state: initialState<T>() }))
  const client = useQueryClient()
  const retryRef = useRef<(() => void) | undefined>(undefined)
  const onCompletedRef = useRef(onCompleted)
  const { mutateAsync } = useMutation({
    gcTime: 0,
    mutationFn: ({
      id,
      cursor,
      generation
    }: {
      id: string
      cursor: number
      generation: number
    }) => {
      if (!isAuthGenerationCurrent(generation)) throw new SessionChangedError()
      return getProjectTaskLogIncrements(id, { afterEventId: cursor, limit: 500 })
    }
  })
  useEffect(() => {
    onCompletedRef.current = onCompleted
  }, [onCompleted])
  const terminalRef = useRef(terminal)
  const endSession = useRef<() => void>(undefined)
  useEffect(() => {
    terminalRef.current = terminal
    if (terminal) endSession.current?.()
  }, [terminal])
  const retry = useCallback(() => retryRef.current?.(), [])

  useEffect(() => {
    // 每个 effect 拥有游标、锁与定时器；旧 finally 只能清理自己。
    let disposed = false
    const isCurrent = () => !disposed && isAuthGenerationCurrent(generation)
    let cursor = 0
    let targetCursor = 0
    let draining = false
    let pendingDrain = false
    let completedEvent: ProjectTaskLogCompletedEvent | null = null
    let completionNotified = false
    let retryTimer: number | undefined
    let reconnectTimer: number | undefined
    let eventSource: EventSource | undefined
    let reconnectDelay = RECONNECT_INITIAL_DELAY_MS
    let retryDelay = INCREMENT_RETRY_DELAY_MS
    let manualRetryRequired = false
    const controller = new AbortController()
    const read = createReader?.()
    const cacheKey =
      taskId && readTerminalSnapshot
        ? projectQueryKeys.taskLogTranscript(taskId, generation)
        : undefined
    const cacheTranscript = (transcript: T | undefined) => {
      if (cacheKey && transcript !== undefined) client.setQueryData(cacheKey, transcript)
    }
    let state = initialState<T>()
    const publish = (patch: Partial<typeof state>) => {
      if (!isCurrent()) return
      state = { ...state, ...patch }
      setSession({ generation, taskId, state })
    }
    const clearRetry = () => {
      if (retryTimer !== undefined) window.clearTimeout(retryTimer)
      retryTimer = undefined
    }
    const closeSource = () => {
      if (eventSource) {
        eventSource.onopen = null
        eventSource.onerror = null
        eventSource.close()
        eventSource = undefined
      }
    }
    const drain = async () => {
      if (!isCurrent() || !enabled || !taskId || completionNotified) return
      if (manualRetryRequired || retryTimer !== undefined) return
      if (draining) {
        pendingDrain = true
        return
      }
      draining = true
      pendingDrain = false
      publish({ error: null, isFetching: true })
      try {
        let keepReading = true
        while (keepReading && isCurrent()) {
          const previousCursor = cursor
          const response = await mutateAsync({ id: taskId, cursor, generation })
          if (!isCurrent()) return
          retryDelay = INCREMENT_RETRY_DELAY_MS
          cursor = response.latestEventId
          const ended =
            !response.hasMore &&
            (terminalRef.current ||
              Boolean(completedEvent && cursor >= completedEvent.latestEventId))
          publish({
            ...(terminalRef.current && read ? { cursor } : appendTaskLogIncrement(state, response)),
            transcript: read?.(response.logs.stdout.content, ended)
          })
          if (ended && cursor >= targetCursor) cacheTranscript(state.transcript)
          keepReading =
            response.hasMore || pendingDrain || (cursor < targetCursor && cursor > previousCursor)
          pendingDrain = false
        }
        if (
          isCurrent() &&
          completedEvent &&
          cursor >= completedEvent.latestEventId &&
          !completionNotified
        ) {
          completionNotified = true
          publish({ completed: true, connectionStatus: 'completed' })
          onCompletedRef.current?.(completedEvent)
        }
      } catch (reason) {
        if (!isCurrent()) return
        publish({ error: reason instanceof Error ? reason : new Error('实时日志读取失败') })
        if (mustRetryManually(reason)) {
          manualRetryRequired = true
          closeSource()
          return
        }
        retryTimer = window.setTimeout(() => {
          retryTimer = undefined
          void drain()
        }, retryDelay)
        retryDelay = Math.min(retryDelay * 2, INCREMENT_MAX_DELAY_MS)
      } finally {
        draining = false
        if (isCurrent()) publish({ isFetching: false })
      }
    }
    const connect = () => {
      if (
        !isCurrent() ||
        eventSource ||
        manualRetryRequired ||
        completedEvent ||
        terminalRef.current
      )
        return
      if (typeof EventSource === 'undefined') {
        publish({ error: new Error('当前浏览器不支持实时日志连接') })
        return
      }
      publish({
        connectionStatus:
          reconnectDelay > RECONNECT_INITIAL_DELAY_MS ? 'reconnecting' : 'connecting'
      })
      const source = new EventSource(
        `/api/tasks/${encodeURIComponent(taskId!)}/log-notifications?afterEventId=${cursor}`,
        { withCredentials: true }
      )
      eventSource = source
      source.onopen = () => {
        if (!isCurrent() || eventSource !== source) return
        const recovered = reconnectDelay > RECONNECT_INITIAL_DELAY_MS
        reconnectDelay = RECONNECT_INITIAL_DELAY_MS
        publish({ connectionStatus: 'connected' })
        if (recovered) void drain()
      }
      source.addEventListener('task.log.updated', (rawEvent) => {
        if (!isCurrent() || eventSource !== source) return
        const event = parseEvent<ProjectTaskLogUpdatedEvent>(rawEvent)
        if (!event || event.taskId !== taskId) return
        targetCursor = Math.max(targetCursor, event.latestEventId)
        void drain()
      })
      source.addEventListener('task.log.completed', (rawEvent) => {
        if (!isCurrent() || eventSource !== source) return
        const event = parseEvent<ProjectTaskLogCompletedEvent>(rawEvent)
        if (!event || event.taskId !== taskId) return
        completedEvent = event
        targetCursor = Math.max(targetCursor, event.latestEventId)
        closeSource()
        void drain()
      })
      source.onerror = () => {
        if (!isCurrent() || eventSource !== source) return
        closeSource()
        publish({ connectionStatus: 'reconnecting' })
        const delay = reconnectDelay
        reconnectDelay = Math.min(reconnectDelay * 2, RECONNECT_MAX_DELAY_MS)
        reconnectTimer = window.setTimeout(connect, delay)
      }
    }
    let retrySnapshot = false
    const loadTerminal = async () => {
      if (!taskId || !readTerminalSnapshot) return
      retrySnapshot = false
      publish({ error: null, isFetching: true })
      try {
        const transcript = await readTerminalSnapshot(taskId, controller.signal)
        if (!isCurrent()) return
        if (transcript !== undefined) {
          cacheTranscript(transcript)
          publish({ transcript, isFetching: false, completed: true, connectionStatus: 'completed' })
          return
        }
      } catch (reason) {
        if (!isCurrent()) return
        if (mustRetryManually(reason)) {
          retrySnapshot = true
          publish({ error: reason, isFetching: false })
          return
        }
      }
      void drain()
    }
    const retrySession = () => {
      if (retrySnapshot) {
        void loadTerminal()
        return
      }
      clearRetry()
      retryDelay = INCREMENT_RETRY_DELAY_MS
      if (manualRetryRequired) {
        manualRetryRequired = false
        connect()
      }
      void drain()
    }
    endSession.current = () => {
      closeSource()
      void drain()
    }
    retryRef.current = retrySession
    const handleVisibilityChange = () => {
      if (!terminalRef.current && document.visibilityState === 'visible') void drain()
    }
    const dispose = () => {
      disposed = true
      controller.abort()
      if (retryRef.current === retrySession) {
        retryRef.current = undefined
        endSession.current = undefined
      }
      closeSource()
      clearRetry()
      if (reconnectTimer !== undefined) window.clearTimeout(reconnectTimer)
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
    const unsubscribe = subscribeAuthSession(dispose)
    publish(state)
    if (enabled && taskId) {
      if (!terminalRef.current)
        document.addEventListener('visibilitychange', handleVisibilityChange)
      const cached = terminalRef.current && cacheKey ? client.getQueryData<T>(cacheKey) : undefined
      if (cached !== undefined) {
        publish({ transcript: cached, completed: true, connectionStatus: 'completed' })
      } else if (terminalRef.current && readTerminalSnapshot) {
        void loadTerminal()
      } else {
        connect()
        void drain()
      }
    }
    return () => {
      unsubscribe()
      dispose()
    }
  }, [client, enabled, generation, mutateAsync, taskId, createReader, readTerminalSnapshot])
  return {
    ...(enabled && session.generation === generation && session.taskId === taskId
      ? session.state
      : initialState<T>()),
    retry
  }
}
