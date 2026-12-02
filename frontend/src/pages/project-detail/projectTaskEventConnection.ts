import { useSyncExternalStore } from 'react'

import { getAuthGeneration, subscribeAuthSession } from '@/store/authSession'

const connections = new Set<string>()
const listeners = new Set<() => void>()
const keyOf = (projectId: string, generation: number) => `${generation}:${projectId}`

export function setProjectTaskEventsConnected(
  projectId: string,
  generation: number,
  connected: boolean
) {
  const key = keyOf(projectId, generation)
  if (connections.has(key) === connected) return
  if (connected) connections.add(key)
  else connections.delete(key)
  listeners.forEach((listener) => listener())
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  const unsubscribeAuth = subscribeAuthSession(listener)
  return () => {
    listeners.delete(listener)
    unsubscribeAuth()
  }
}

export function useProjectTaskEventsConnected(projectId: string) {
  return useSyncExternalStore(
    subscribe,
    () => connections.has(keyOf(projectId, getAuthGeneration())),
    () => false
  )
}
