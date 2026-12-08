import { type ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'

import * as knowledgeApi from '@/api/project/knowledge-base'
import { getProjectStageReadiness } from '@/api/project/workflow'
import { createKnowledgeScan } from '@/test/knowledge-base-fixtures'
import { createTestQueryClient } from '@/test/test-utils'
import type { ProjectStageReadiness } from '@/types/project'
import { feedback } from '@/utils/feedback'

import { projectQueryKeys } from '../../queryKeys'
import { initialScanConfig } from './types'
import { useKnowledgeBaseDrawer } from './useKnowledgeBaseDrawer'

vi.mock('@/api/project/knowledge-base', async (original) => ({
  ...(await original<typeof knowledgeApi>()),
  createProjectKnowledgeBaseScan: vi.fn(),
  getProjectKnowledgeBaseScanLatest: vi.fn()
}))
vi.mock('@/api/project/workflow', () => ({ getProjectStageReadiness: vi.fn() }))
vi.mock('@/utils/feedback', () => ({ feedback: { success: vi.fn(), error: vi.fn() } }))

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: Error) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}
function readiness(
  sourceRevisionId = 'source-1',
  runtimeEnvironmentVersion = 1
): ProjectStageReadiness {
  return {
    stageId: 'kb',
    context: { sourceRevisionId, runtimeEnvironmentVersion },
    prerequisites: ['ACTIVE_SOURCE', 'X86_BUILD'].map((key) => ({
      key,
      status: 'SATISFIED',
      referenceId: null,
      reasonCode: 'READY',
      details: {}
    }))
  }
}
function latest(scanId?: string) {
  return {
    context: readiness().context,
    freshness: scanId ? ('CURRENT' as const) : ('EMPTY' as const),
    execution: null,
    result: scanId ? createKnowledgeScan({ id: scanId }) : null
  }
}
function setup() {
  const client = createTestQueryClient()
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
  return { client, ...renderHook(() => useKnowledgeBaseDrawer('project-1', true), { wrapper }) }
}
beforeEach(() => {
  vi.mocked(getProjectStageReadiness).mockResolvedValue(readiness())
  vi.mocked(knowledgeApi.getProjectKnowledgeBaseScanLatest).mockResolvedValue(latest())
})

it.each(['source', 'environment'] as const)(
  'isolates old and new scan submissions when the %s context changes',
  async (change) => {
    const old = deferred<void>()
    vi.mocked(knowledgeApi.createProjectKnowledgeBaseScan).mockReturnValueOnce(old.promise)
    const { result, client } = setup()
    act(() => result.current.showConfig())
    await waitFor(() => expect(result.current.x86BuildReady).toBe(true))
    vi.spyOn(result.current.form, 'validateFields').mockResolvedValue(initialScanConfig)
    let pending!: Promise<unknown>
    act(() => {
      pending = result.current.handleCreateScan()
    })
    await waitFor(() => expect(knowledgeApi.createProjectKnowledgeBaseScan).toHaveBeenCalledOnce())
    const updatedReadiness = change === 'source' ? readiness('source-2') : readiness('source-1', 2)
    vi.mocked(getProjectStageReadiness).mockResolvedValue(updatedReadiness)
    act(() => client.setQueryData(projectQueryKeys.readiness('project-1', 'kb'), updatedReadiness))
    await waitFor(() =>
      expect(result.current.readinessQuery.data?.context).toEqual(updatedReadiness.context)
    )
    expect(result.current.isCreating).toBe(false)
    const current = deferred<void>()
    vi.mocked(knowledgeApi.createProjectKnowledgeBaseScan).mockReturnValueOnce(current.promise)
    let next!: Promise<unknown>
    act(() => {
      next = result.current.handleCreateScan()
    })
    await waitFor(() =>
      expect(knowledgeApi.createProjectKnowledgeBaseScan).toHaveBeenCalledTimes(2)
    )
    await act(async () => {
      old.resolve()
      await pending
    })
    expect(feedback.success).not.toHaveBeenCalled()
    expect(result.current.view.type).toBe('config')
    expect(result.current.submitted).toBe(false)
    expect(result.current.isCreating).toBe(true)
    await act(async () => {
      current.resolve()
      await next
    })
    expect(feedback.success).toHaveBeenCalledExactlyOnceWith('知识库扫描已启动')
    expect(result.current.submitted).toBe(true)
    expect(result.current.isCreating).toBe(false)
    expect(result.current.view.type).toBe('results')
    client.clear()
  }
)

it('does not submit when the fresh readiness response identifies a different source', async () => {
  const { result } = setup()
  act(() => result.current.showConfig())
  await waitFor(() => expect(result.current.sourceReady).toBe(true))
  vi.spyOn(result.current.form, 'validateFields').mockResolvedValue(initialScanConfig)
  vi.mocked(getProjectStageReadiness).mockResolvedValue(readiness('source-2'))
  await act(async () => {
    await result.current.handleCreateScan()
  })
  expect(knowledgeApi.createProjectKnowledgeBaseScan).not.toHaveBeenCalled()
  expect(result.current.view.type).toBe('config')
})

it.each(['source', 'environment'] as const)(
  'does not send a scan whose %s context changes during form validation',
  async (change) => {
    const validation = deferred<typeof initialScanConfig>()
    const { result, client } = setup()
    act(() => result.current.showConfig())
    await waitFor(() => expect(result.current.x86BuildReady).toBe(true))
    vi.spyOn(result.current.form, 'validateFields').mockReturnValueOnce(validation.promise)
    let pending!: Promise<unknown>
    act(() => {
      pending = result.current.handleCreateScan()
    })
    act(() =>
      client.setQueryData(
        projectQueryKeys.readiness('project-1', 'kb'),
        change === 'source' ? readiness('source-2') : readiness('source-1', 2)
      )
    )
    await waitFor(() =>
      expect(result.current.readinessQuery.data?.context).toEqual(
        change === 'source' ? readiness('source-2').context : readiness('source-1', 2).context
      )
    )
    await act(async () => {
      validation.resolve(initialScanConfig)
      await pending
    })
    expect(knowledgeApi.createProjectKnowledgeBaseScan).not.toHaveBeenCalled()
    expect(feedback.success).not.toHaveBeenCalled()
    expect(result.current.view.type).toBe('config')
    expect(result.current.isCreating).toBe(false)
    client.clear()
  }
)
