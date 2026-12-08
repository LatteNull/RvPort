import { createContext, useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react'

import type { TaskLogStreamResult } from '../hooks/useTaskLogStream'

export interface ExecutionLogSource {
  diagnostic?: boolean
  taskId: string
  status?: string | null
  stream?: TaskLogStreamResult
  onRefresh?: () => void
}

type LogView = ExecutionLogSource & { trigger: HTMLButtonElement; detached?: boolean }
interface LogNavigation {
  open: (trigger: HTMLButtonElement, source: ExecutionLogSource) => void
  update: (trigger: HTMLButtonElement, source: ExecutionLogSource | null) => void
}
export const ExecutionLogNavigation = createContext<LogNavigation | null>(null)

export function useExecutionLogView(visible: boolean) {
  const [log, setLog] = useState<LogView | null>(null)
  if (!visible && log) setLog(null)
  const origin = useRef<{ trigger: HTMLButtonElement; positions: [HTMLElement, number][] } | null>(
    null
  )
  const navigation = useMemo<LogNavigation>(
    () => ({
      open(trigger, source) {
        const positions: [HTMLElement, number][] = []
        for (let node = trigger.parentElement; node; node = node.parentElement) {
          if (
            node.scrollHeight > node.clientHeight &&
            /^(auto|scroll)$/.test(getComputedStyle(node).overflowY)
          ) {
            positions.push([node, node.scrollTop])
          }
        }
        origin.current = { trigger, positions }
        setLog({ ...source, trigger })
      },
      update(trigger, source) {
        if (origin.current?.trigger !== trigger) return
        setLog((current) => {
          if (current?.trigger !== trigger) return current
          if (source?.taskId === current.taskId) return { ...source, trigger }
          return current.detached ? current : { ...current, stream: undefined, detached: true }
        })
      }
    }),
    []
  )
  const back = useCallback(() => setLog(null), [])
  useLayoutEffect(() => {
    if (!visible) {
      origin.current = null
    } else if (!log && origin.current) {
      const { trigger, positions } = origin.current
      origin.current = null
      for (const [node, top] of positions) node.scrollTop = top
      if (trigger.isConnected) trigger.focus({ preventScroll: true })
    }
  }, [log, visible])
  return { log, navigation, back }
}
