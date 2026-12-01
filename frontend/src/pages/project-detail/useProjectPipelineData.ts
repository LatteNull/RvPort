import { useCallback, useMemo } from 'react'

import { projectStageConfig } from '@/config/project-status'

import { useProjectOverview } from './useProjectOverview'
import { getCurrentWorkflowStageId, getWorkflowStageTitle } from './Workflow/stageData'

export function useProjectPipelineData(projectId?: string) {
  const {
    data: overview,
    isError,
    isLoading,
    isFetching,
    refetch: refetchOverview
  } = useProjectOverview(projectId)
  const refetch = useCallback(async () => {
    const result = await refetchOverview()
    return result.isSuccess ? result.data : undefined
  }, [refetchOverview])

  const recommendedStageId = overview
    ? getCurrentWorkflowStageId(overview.workflow.recommendedStageId, overview)
    : undefined

  const workflowStatus = useMemo(() => {
    if (!overview) return undefined
    const migration = overview.workflow.stages.find((stage) => stage.id === 'ai-migration')
    // 后端拆分 AI 与人工阶段，工作台仍使用同一个「迁移修复」入口。
    const stages = migration
      ? overview.workflow.stages
          .filter((stage) => stage.id !== 'ai-migration')
          .map((stage) => (stage.id === 'manual' ? { ...migration, id: 'manual' as const } : stage))
      : overview.workflow.stages
    if (migration && !stages.some((stage) => stage.id === 'manual'))
      stages.push({ ...migration, id: 'manual' })
    return {
      projectId: overview.project.id,
      currentStageId: recommendedStageId ?? '',
      stages,
      activeEdgeIds: [],
      updatedAt: overview.project.updatedAt ?? overview.project.createdAt
    }
  }, [overview, recommendedStageId])

  const currentStageTitle =
    getWorkflowStageTitle(recommendedStageId ?? undefined) ??
    (overview ? projectStageConfig[overview.project.stage].label : undefined) ??
    ''

  return {
    overview,
    isFetching,
    workflowStatus,
    currentStageTitle,
    isError,
    isLoading,
    refetch
  }
}
