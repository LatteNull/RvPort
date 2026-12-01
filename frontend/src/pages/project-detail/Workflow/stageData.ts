import type {
  ProjectOverview,
  ProjectOverviewTask,
  ProjectPanelId,
  ProjectPipelineStageStatus,
  ProjectWorkflowStatus
} from '@/types/project'

import { normalizeProjectPipelineStageStatus } from '../stageStatus'
import { deriveWorkflowPresentation, getWorkflowAssistText } from './presentation'
import { workflowStageById } from './topology'

const taskStageIds = new Map([
  ['SOURCE_GIT_SYNC', 'assets'],
  ['SOURCE_DEPLOY', 'assets'],
  ['ENV_TEST_CONNECTION', 'env'],
  ['ENV_COLLECT', 'env'],
  ['ENV_RUN_SCRIPT', 'env'],
  ['DEPENDENCY_ANALYSIS', 'rv-dependency-analysis'],
  ['DEPENDENCY_AUTO_FIX', 'rv-dependency-analysis'],
  ['KB_SCAN', 'kb'],
  ['AI_MIGRATION', 'manual'],
  ['KB_AI_EXTENSION', 'kb'],
  ['MEMORY_ORDER_ANALYSIS', 'memory-order-analysis'],
  ['FLOATING_POINT_ANALYSIS', 'floating-point-analysis'],
  ['REPORT_GENERATE', 'report'],
  ['REPORT_COMPARE', 'report'],
  ['RECHECK_DIFF', 'report'],
  ['AUTOMATED_TEST', 'test'],
  ['TEST_LOG_COMPARE', 'test-comparison'],
  ['ARCHIVE_PROJECT', 'archive']
])

const buildStageIds = new Map([
  ['SOURCE_ONLY', 'x86-build'],
  ['BOTH', 'build']
])

export function getExecutingWorkflowStages(tasks?: ProjectOverviewTask[]) {
  const stageIds = new Set<string>()
  for (const task of tasks ?? []) {
    if (task.status !== 'RUNNING') continue
    const stageId =
      task.type === 'BUILD_VALIDATION'
        ? buildStageIds.get(task.resource?.mode ?? '')
        : taskStageIds.get(task.type)
    if (stageId) stageIds.add(stageId)
  }
  return stageIds
}

export function getCurrentWorkflowStageId(
  recommendedStageId: ProjectPanelId | 'ai-migration' | null,
  overview?: ProjectOverview
) {
  if (recommendedStageId === 'ai-migration') return 'manual'
  if (!overview || (recommendedStageId !== 'env' && recommendedStageId !== 'kb'))
    return recommendedStageId

  const env = overview.workflow.stages.find((stage) => stage.id === 'env')
  const kb = overview.workflow.stages.find((stage) => stage.id === 'kb')
  if (recommendedStageId === 'kb' && kb?.status === 'RUNNING') return 'kb'
  if (recommendedStageId === 'env' && env?.status === 'RUNNING') return 'env'
  if (!overview.currentContext.activeSourceRevision) return 'assets'
  if (kb?.status === 'DONE' || kb?.canStart === false) return recommendedStageId
  return 'kb'
}

export function getWorkflowStageTitle(stageId?: string) {
  return workflowStageById.get(stageId ?? '')?.title
}

export function getWorkflowStageData(stageId?: string, workflowStatus?: ProjectWorkflowStatus) {
  const stage = workflowStageById.get(stageId ?? '')

  if (!stage) return null

  const presentation = deriveWorkflowPresentation(workflowStatus).get(stage.id)
  const status = presentation?.status ?? (stage.status.toUpperCase() as ProjectPipelineStageStatus)
  const assistStatus = presentation?.assistStatus ?? null
  const fact = workflowStatus?.stages.find((item) => item.id === stage.id)
  const analysisWarning =
    fact?.analysisStatus === 'PARTIAL' || fact?.analysisComplete === false
      ? '部分分析完成'
      : undefined

  return {
    analysisWarning,
    assistStatus,
    assistText: assistStatus
      ? getWorkflowAssistText(assistStatus, presentation?.dependencyIds ?? [])
      : undefined,
    id: stage.id,
    order: stage.order,
    optionalLabel: stage.optionalLabel,
    subtitle: '',
    title: stage.title,
    status: normalizeProjectPipelineStageStatus(status)
  }
}
