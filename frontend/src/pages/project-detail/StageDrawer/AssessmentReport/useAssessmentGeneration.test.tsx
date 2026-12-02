import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { AxiosError } from 'axios'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { advanceAuthSession, getAuthGeneration } from '@/store/authSession'
import {
  createAssessmentLatest,
  createAssessmentReadiness,
  createAssessmentRun
} from '@/test/assessment-review-fixtures'
import { createEvaluationReport, createReportTask } from '@/test/evaluation-report-fixtures'
import { createTestQueryClient } from '@/test/test-utils'

import { assessmentReviewQueryKeys as keys } from '../../assessmentReviewQueryKeys'
import { setProjectTaskEventsConnected } from '../../projectTaskEventConnection'
import { useAssessmentGeneration } from './useAssessmentGeneration'

const api = vi.hoisted(() => ({
  getModelStageAssignments: vi.fn(),
  getAssessmentReadiness: vi.fn(),
  getAssessmentLatest: vi.fn(),
  getAssessmentInputPreview: vi.fn(),
  generateAssessment: vi.fn(),
  getProjectTask: vi.fn(),
  getProjectEvaluationReport: vi.fn()
}))
vi.mock('@/api/admin/models', () => ({ getModelStageAssignments: api.getModelStageAssignments }))
vi.mock('@/api/project/assessment-review', () => api)
vi.mock('@/api/project/build-validation', () => ({ getProjectTask: api.getProjectTask }))
vi.mock('@/api/project/assessment-report', () => ({
  getProjectEvaluationReport: api.getProjectEvaluationReport
}))
vi.mock('@/utils/feedback', () => ({ feedback: { success: vi.fn(), error: vi.fn() } }))

const clients: ReturnType<typeof createTestQueryClient>[] = []
function setup(project = 'p', active = true) {
  const client = createTestQueryClient()
  clients.push(client)
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
  return {
    client,
    ...renderHook(({ id, enabled }) => useAssessmentGeneration(id, enabled), {
      initialProps: { id: project, enabled: active },
      wrapper
    })
  }
}
function conflict() {
  return new AxiosError('Conflict', undefined, undefined, undefined, { status: 409 } as never)
}
beforeEach(() => {
  vi.clearAllMocks()
  api.getModelStageAssignments.mockResolvedValue([])
  api.getAssessmentReadiness.mockResolvedValue(createAssessmentReadiness())
  api.getAssessmentLatest.mockResolvedValue(createAssessmentLatest())
  api.getAssessmentInputPreview.mockResolvedValue({
    items: [],
    total: 0,
    page: 1,
    pageSize: 5,
    hasMore: false
  })
  api.generateAssessment.mockResolvedValue({
    ...createReportTask(),
    id: 'new-task',
    reportId: 'new-report'
  })
  api.getProjectTask.mockResolvedValue({ ...createReportTask(), id: 'new-task', status: 'RUNNING' })
  api.getProjectEvaluationReport.mockResolvedValue(createEvaluationReport({ id: 'report-1' }))
})
afterEach(() => {
  for (const client of clients.splice(0)) client.clear()
})

describe('assessment generation ownership', () => {
  it('sends authoritative Context, regeneration baseline, STANDARD and an explicit key', async () => {
    api.getAssessmentReadiness.mockResolvedValue(
      createAssessmentReadiness({
        regenerationBaseReportId: 'base',
        regenerationBaseDraftVersion: 7
      })
    )
    const { result } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    await act(() => result.current.generate('STANDARD'))
    expect(api.generateAssessment).toHaveBeenCalledWith(
      'p',
      {
        sourceRevisionId: 'source-1',
        mode: 'STANDARD',
        selectionToken: 'selection',
        baseReportId: 'base',
        expectedDraftVersion: 7
      },
      expect.any(String)
    )
    await waitFor(() => expect(result.current.busy).toBe(true))
    expect(result.current.canGenerate('STANDARD')).toBe(false)
    expect(api.getProjectTask).toHaveBeenCalledWith('new-task')
  })

  it('uses SSE while connected, polls at 15 seconds only when disconnected, and stops after reconnection', async () => {
    const generation = getAuthGeneration()
    setProjectTaskEventsConnected('p', generation, true)
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        latestGeneration: createAssessmentRun({ taskId: 'live-task', status: 'RUNNING' })
      })
    )
    const view = setup()
    await waitFor(() => expect(view.result.current.task.data?.status).toBe('RUNNING'))
    const latestCalls = api.getAssessmentLatest.mock.calls.length
    const taskCalls = api.getProjectTask.mock.calls.length
    vi.useFakeTimers()
    try {
      await act(() => vi.advanceTimersByTimeAsync(30000))
      expect(api.getAssessmentLatest).toHaveBeenCalledTimes(latestCalls)
      expect(api.getProjectTask).toHaveBeenCalledTimes(taskCalls)
      act(() => setProjectTaskEventsConnected('p', generation, false))
      await act(() => vi.advanceTimersByTimeAsync(14999))
      expect(api.getProjectTask).toHaveBeenCalledTimes(taskCalls)
      await act(() => vi.advanceTimersByTimeAsync(2))
      expect(api.getAssessmentLatest).toHaveBeenCalledTimes(latestCalls + 1)
      expect(api.getProjectTask).toHaveBeenCalledTimes(taskCalls + 1)
      act(() => setProjectTaskEventsConnected('p', generation, true))
      await act(() => vi.advanceTimersByTimeAsync(30000))
      expect(api.getProjectTask).toHaveBeenCalledTimes(taskCalls + 1)
      expect(api.getAssessmentLatest).toHaveBeenCalledTimes(latestCalls + 1)
    } finally {
      view.unmount()
      setProjectTaskEventsConnected('p', generation, false)
      vi.useRealTimers()
    }
  })

  it('allows a complete zero-finding source and refuses missing analysis', async () => {
    const { result, client } = setup()
    await waitFor(() => expect(result.current.preview.data?.total).toBe(0))
    expect(result.current.canGenerate('STANDARD')).toBe(true)
    act(() =>
      client.setQueryData(
        keys.readiness('p'),
        createAssessmentReadiness({ canGenerateStandard: false })
      )
    )
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(false))
    await act(() => result.current.generate('STANDARD'))
    expect(api.generateAssessment).not.toHaveBeenCalled()
  })

  it('reuses the same key after a transport failure and locks duplicate clicks', async () => {
    api.generateAssessment.mockRejectedValueOnce(new AxiosError('Network failed'))
    const { result } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    await act(() => result.current.generate('STANDARD'))
    const key = api.generateAssessment.mock.calls[0][2]
    let finish!: (value: unknown) => void
    api.generateAssessment.mockImplementation(
      () =>
        new Promise((resolve) => {
          finish = resolve
        })
    )
    let pending: unknown
    act(() => {
      pending = result.current.generate('STANDARD')
      void result.current.generate('STANDARD')
    })
    await waitFor(() => expect(api.generateAssessment).toHaveBeenCalledTimes(2))
    expect(api.generateAssessment.mock.calls[1][2]).toBe(key)
    await act(async () => {
      finish({ ...createReportTask(), id: 'new-task', reportId: 'new-report' })
      await pending
    })
  })

  it('refreshes a 409 baseline and uses a different key for the new request', async () => {
    api.generateAssessment.mockRejectedValueOnce(conflict())
    const { result } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    api.getAssessmentReadiness.mockResolvedValue(
      createAssessmentReadiness({
        selectionToken: 'updated',
        regenerationBaseDraftVersion: 9,
        regenerationBaseReportId: 'base'
      })
    )
    await act(() => result.current.generate('STANDARD'))
    await waitFor(() => expect(result.current.readiness.data?.selectionToken).toBe('updated'))
    await act(() => result.current.generate('STANDARD'))
    expect(api.generateAssessment.mock.calls[1][1]).toMatchObject({
      selectionToken: 'updated',
      expectedDraftVersion: 9
    })
    expect(api.generateAssessment.mock.calls[1][2]).not.toBe(
      api.generateAssessment.mock.calls[0][2]
    )
  })

  it('recovers a running task from latest after remount without local generated flags', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        latestGeneration: createAssessmentRun({ taskId: 'restored', status: 'RUNNING' })
      })
    )
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'restored',
      status: 'RUNNING'
    })
    const first = setup()
    await waitFor(() => expect(first.result.current.busy).toBe(true))
    first.unmount()
    const next = setup()
    await waitFor(() => expect(next.result.current.task.data?.id).toBe('restored'))
    expect(api.generateAssessment).not.toHaveBeenCalled()
    expect(next.result.current.busy).toBe(true)
  })

  it('keeps an accepted generation busy before the task status is readable', async () => {
    api.getProjectTask.mockImplementation(() => new Promise(() => {}))
    const { result } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    await act(() => result.current.generate('STANDARD'))
    expect(result.current.task.isPending).toBe(true)
    expect(result.current.busy).toBe(true)
    expect(result.current.canGenerate('STANDARD')).toBe(false)
  })

  it('keeps the successful current report separate from a failed latest attempt', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        currentReport: createAssessmentRun(),
        latestGeneration: createAssessmentRun({
          reportId: 'failed',
          taskId: 'failed-task',
          status: 'FAILED'
        })
      })
    )
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'failed-task',
      status: 'FAILED',
      errorMessage: '生成失败'
    })
    const { result } = setup()
    await waitFor(() => expect(result.current.report.data?.id).toBe('report-1'))
    expect(result.current.report.data?.status).toBe('SUCCEEDED')
    expect(result.current.task.data?.status).toBe('FAILED')
    expect(result.current.canGenerate('STANDARD')).toBe(true)
  })

  it('refreshes the fixed report when a task reaches success', async () => {
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'new-task',
      status: 'SUCCEEDED'
    })
    const { result } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        currentReport: createAssessmentRun(),
        latestGeneration: createAssessmentRun({ taskId: 'new-task' })
      })
    )
    await act(() => result.current.generate('STANDARD'))
    await waitFor(() => expect(result.current.report.data?.id).toBe('report-1'))
    expect(result.current.busy).toBe(false)
  })

  it('follows a later authoritative generation rather than a previously accepted task', async () => {
    const { result, client } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    await act(() => result.current.generate('STANDARD'))
    act(() =>
      client.setQueryData(
        keys.latest('p'),
        createAssessmentLatest({
          latestGeneration: createAssessmentRun({ taskId: 'another-task', status: 'RUNNING' })
        })
      )
    )
    await waitFor(() => expect(api.getProjectTask).toHaveBeenCalledWith('another-task'))
  })

  it('does not treat a local model preview as personal AI eligibility', async () => {
    window.localStorage.setItem('rvport:model-binding-preview:assessment', 'configured')
    const { result, client } = setup()
    await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
    await act(() => result.current.generate('AI_ENHANCED'))
    expect(api.generateAssessment).not.toHaveBeenCalled()
    act(() =>
      client.setQueryData(
        keys.readiness('p'),
        createAssessmentReadiness({ canGenerateAi: true, aiBlockers: [] })
      )
    )
    await waitFor(() => expect(result.current.canGenerate('AI_ENHANCED')).toBe(true))
    await act(() => result.current.generate('AI_ENHANCED'))
    expect(api.generateAssessment.mock.calls[0][1].mode).toBe('AI_ENHANCED')
    window.localStorage.clear()
  })

  it('prevents generation when readiness is malformed or a request failed', async () => {
    api.getAssessmentReadiness.mockResolvedValue({ canGenerateStandard: true })
    const { result } = setup()
    await waitFor(() => expect(result.current.invalidReadiness).toBe(true))
    await act(() => result.current.generate('STANDARD'))
    expect(api.generateAssessment).not.toHaveBeenCalled()
  })

  it.each(['closed', 'project', 'auth'])(
    'ignores late submission UI updates after %s changes',
    async (change) => {
      let finish!: (value: unknown) => void
      api.generateAssessment.mockImplementation(
        () =>
          new Promise((resolve) => {
            finish = resolve
          })
      )
      const { result, rerender } = setup()
      await waitFor(() => expect(result.current.canGenerate('STANDARD')).toBe(true))
      let pending: unknown
      act(() => {
        pending = result.current.generate('STANDARD')
      })
      await waitFor(() => expect(api.generateAssessment).toHaveBeenCalledTimes(1))
      if (change === 'closed') rerender({ id: 'p', enabled: false })
      if (change === 'project') rerender({ id: 'other', enabled: true })
      if (change === 'auth')
        act(() => {
          advanceAuthSession()
        })
      await act(async () => {
        finish({ ...createReportTask(), id: 'new-task', reportId: 'new-report' })
        await pending
      })
      expect(api.getProjectTask).not.toHaveBeenCalledWith('new-task')
    }
  )
})
