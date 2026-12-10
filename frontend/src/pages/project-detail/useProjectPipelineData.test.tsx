import { act, renderHook, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { createTestQueryClient } from '@/test/test-utils'
import type { ProjectOverview } from '@/types/project'

const { getProjectOverview } = vi.hoisted(() => ({ getProjectOverview: vi.fn() }))

vi.mock('@/api/project/projects', () => ({ getProjectOverview }))

import { QueryClientProvider } from '@tanstack/react-query'

import { useProjectPipelineData } from './useProjectPipelineData'
import { getExecutingWorkflowStages } from './Workflow/stageData'

const overview: ProjectOverview = {
  project: {
    id: 'project-1',
    name: 'demo',
    description: null,
    sourceArch: 'x86_64',
    targetArch: 'riscv64',
    stage: 'PROJECT_CREATED',
    status: 'ACTIVE',
    sourceInputType: 'GIT',
    createdBy: 'user-1',
    createdAt: '2026-07-20T00:00:00Z',
    updatedAt: null,
    highRiskCount: 0,
    latestScanAt: null,
    latestBuildStatus: null,
    latestTestStatus: null
  },
  currentContext: {
    activeSourceRevision: {
      active: true,
      id: 'source-1',
      type: 'GIT',
      version: 'v1.0.0',
      versionNote: '',
      updatedAt: '2026-07-20T00:00:00Z'
    },
    runtimeEnvironments: {
      missing: ['sourceEnvironment', 'targetEnvironment'],
      projectId: 'project-1',
      ready: false,
      sourceEnvironment: null,
      targetEnvironment: null,
      updatedBy: null,
      updatedAt: null,
      version: 1
    }
  },
  workflow: {
    recommendedStageId: 'kb',
    stages: [{ id: 'kb', status: 'RUNNING', reasonCode: 'KB_SCAN_RUNNING' }]
  },
  recentTasks: [],
  latestTaskEventId: 0
}

describe('useProjectPipelineData', () => {
  let queryClient = createTestQueryClient()

  beforeEach(() => {
    queryClient = createTestQueryClient()
    getProjectOverview.mockResolvedValue(overview)
  })

  afterEach(() => {
    queryClient.clear()
  })

  it.each([true, false])(
    'maps the PR31 AI stage and recommendation with legacy manual stage %s',
    async (includeManual) => {
      getProjectOverview.mockResolvedValue({
        ...overview,
        workflow: {
          recommendedStageId: 'ai-migration',
          stages: [
            { id: 'report', status: 'DONE', reasonCode: 'REPORT_READY' },
            { id: 'ai-migration', status: 'RUNNING', reasonCode: 'AI_MIGRATION_RUNNING' },
            { id: 'manual', status: 'PENDING', reasonCode: 'UNCONFIRMED' }
          ].filter((stage) => includeManual || stage.id !== 'manual')
        }
      })
      const { result } = renderHook(() => useProjectPipelineData('project-1'), {
        wrapper: ({ children }) => (
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        )
      })
      await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('manual'))
      expect(result.current.workflowStatus?.stages).toContainEqual({
        id: 'manual',
        status: 'RUNNING',
        reasonCode: 'AI_MIGRATION_RUNNING'
      })
      expect(result.current.currentStageTitle).toBe('AI 迁移流程')
      expect(
        result.current.workflowStatus?.stages.filter((stage) => stage.id === 'manual')
      ).toHaveLength(1)
    }
  )

  it('marks only running AI migration tasks as executing in the repair node', () => {
    expect(
      getExecutingWorkflowStages([
        { id: 't', type: 'AI_MIGRATION', status: 'RUNNING', progress: 0, message: null }
      ])
    ).toEqual(new Set(['manual']))
    expect(
      getExecutingWorkflowStages([
        { id: 't', type: 'AI_MIGRATION', status: 'SUCCEEDED', progress: 100, message: null }
      ])
    ).toEqual(new Set())
  })

  it('does not request data without a project id', () => {
    const { result } = renderHook(() => useProjectPipelineData(), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })

    expect(result.current.isLoading).toBe(false)
    expect(getProjectOverview).not.toHaveBeenCalled()
  })

  it('uses workflow state embedded in the V2 project overview', async () => {
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })

    await waitFor(() => expect(result.current.overview).toEqual(overview))
    expect(result.current.workflowStatus).toMatchObject({
      currentStageId: 'kb',
      stages: [{ id: 'kb', status: 'RUNNING', reasonCode: 'KB_SCAN_RUNNING' }]
    })
    expect(result.current.currentStageTitle).toBe('知识库扫描')
  })

  it.each(['PENDING', 'BLOCKED'] as const)(
    'recommends knowledge-base scanning with an x86 build in %s',
    async (buildStatus) => {
      getProjectOverview.mockResolvedValue({
        ...overview,
        workflow: {
          recommendedStageId: 'kb',
          stages: [
            { id: 'env', status: 'DONE', reasonCode: 'ENV_READY' },
            { id: 'kb', status: 'PENDING', canStart: true, reasonCode: 'KB_SCAN_MISSING' },
            {
              id: 'x86-build',
              status: buildStatus,
              reasonCode: buildStatus === 'BLOCKED' ? 'X86_BUILD_FAILED' : 'X86_BUILD_MISSING'
            }
          ]
        }
      })
      const { result } = renderHook(() => useProjectPipelineData('project-1'), {
        wrapper: ({ children }) => (
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        )
      })

      await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('kb'))
      expect(result.current.currentStageTitle).toBe('知识库扫描')
    }
  )
  it('does not focus an unstarted optional environment when source management needs attention', async () => {
    getProjectOverview.mockResolvedValue({
      ...overview,
      currentContext: { ...overview.currentContext, activeSourceRevision: null },
      workflow: {
        recommendedStageId: 'env',
        stages: [
          { id: 'env', status: 'PENDING', reasonCode: 'ENV_MISSING' },
          { id: 'assets', status: 'PENDING', reasonCode: 'SOURCE_MISSING' }
        ]
      }
    })
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('assets'))
    expect(result.current.currentStageTitle).toBe('源码管理')
  })
  it('recommends knowledge-base scanning when an older overview points to an unconfigured environment', async () => {
    getProjectOverview.mockResolvedValue({
      ...overview,
      workflow: {
        recommendedStageId: 'env',
        stages: [
          { id: 'env', status: 'PENDING', reasonCode: 'ENV_MISSING' },
          { id: 'kb', status: 'PENDING', canStart: true, reasonCode: 'KB_SCAN_MISSING' }
        ]
      }
    })
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('kb'))
    expect(result.current.currentStageTitle).toBe('知识库扫描')
  })
  it('keeps environment focused while its configuration is running', async () => {
    getProjectOverview.mockResolvedValue({
      ...overview,
      workflow: {
        recommendedStageId: 'env',
        stages: [{ id: 'env', status: 'RUNNING', reasonCode: 'ENV_RUNNING' }]
      }
    })
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('env'))
  })
  it('returns to environment after the independent scan is complete', async () => {
    getProjectOverview.mockResolvedValue({
      ...overview,
      workflow: {
        recommendedStageId: 'env',
        stages: [
          { id: 'env', status: 'PENDING', reasonCode: 'ENV_MISSING' },
          { id: 'kb', status: 'DONE', reasonCode: 'KB_COMPLETE' }
        ]
      }
    })
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.workflowStatus?.currentStageId).toBe('env'))
  })
  it('falls back to the project stage when no workflow recommendation exists and uses refreshed timestamps', async () => {
    const current = {
      ...overview,
      project: { ...overview.project, updatedAt: '2026-10-28T00:00:00Z' },
      workflow: { recommendedStageId: null, stages: [] }
    }
    getProjectOverview.mockResolvedValue(current)
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.overview).toEqual(current))
    expect(result.current.workflowStatus).toMatchObject({
      currentStageId: '',
      updatedAt: current.project.updatedAt
    })
    expect(result.current.currentStageTitle).toBe('项目创建')
  })
  it('preserves loaded overview data through a failed refresh and exposes a successful retry', async () => {
    const { result } = renderHook(() => useProjectPipelineData('project-1'), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      )
    })
    await waitFor(() => expect(result.current.overview).toEqual(overview))
    getProjectOverview.mockRejectedValueOnce(new Error('offline'))
    await act(async () => {
      expect(await result.current.refetch()).toBeUndefined()
    })
    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(result.current.overview).toEqual(overview)
    expect(result.current.currentStageTitle).toBe('知识库扫描')
    const refreshed = { ...overview, project: { ...overview.project, name: '新名称' } }
    getProjectOverview.mockResolvedValue(refreshed)
    await act(async () => {
      expect(await result.current.refetch()).toEqual(refreshed)
    })
    await waitFor(() => expect(result.current.isError).toBe(false))
    await waitFor(() => expect(result.current.overview).toEqual(refreshed))
  })
})
