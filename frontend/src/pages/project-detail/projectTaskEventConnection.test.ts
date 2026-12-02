import { act, renderHook } from '@testing-library/react'
import { expect, it } from 'vitest'

import { advanceAuthSession, getAuthGeneration } from '@/store/authSession'

import {
  setProjectTaskEventsConnected,
  useProjectTaskEventsConnected
} from './projectTaskEventConnection'

it('isolates connection state by project and authentication session', () => {
  const generation = getAuthGeneration()
  const view = renderHook(({ project }) => useProjectTaskEventsConnected(project), {
    initialProps: { project: 'project-1' }
  })
  expect(view.result.current).toBe(false)
  act(() => setProjectTaskEventsConnected('project-1', generation, true))
  expect(view.result.current).toBe(true)
  view.rerender({ project: 'project-2' })
  expect(view.result.current).toBe(false)
  view.rerender({ project: 'project-1' })
  expect(view.result.current).toBe(true)
  act(() => advanceAuthSession())
  expect(view.result.current).toBe(false)
  act(() => setProjectTaskEventsConnected('project-1', generation, true))
  expect(view.result.current).toBe(false)
  act(() => setProjectTaskEventsConnected('project-1', getAuthGeneration(), true))
  expect(view.result.current).toBe(true)
  act(() => setProjectTaskEventsConnected('project-1', getAuthGeneration(), false))
  expect(view.result.current).toBe(false)
  view.unmount()
  setProjectTaskEventsConnected('project-1', generation, false)
})
