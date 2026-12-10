import type {
  ModelProfile,
  ModelProfileAgentProbeResult,
  ModelProfileAgentProbeRunStatus,
  ModelProfileStage,
  ModelStageAssignment
} from '@/types/admin/models'

import type { ModelStagePresentation } from './types'

import styles from './index.module.scss'
export const modelStages: ModelStagePresentation[] = [
  {
    readyText: '报告 AI 复核可用',
    stage: 'REPORT_AI_REVIEW',
    title: '结果评估 AI 复核'
  },
  {
    readyText: 'AI 迁移流程模型已绑定',
    stage: 'AI_MIGRATION',
    title: 'AI 迁移流程'
  },
  {
    readyText: '测试结果比较可用',
    stage: 'TEST_LOG_COMPARE',
    title: '测试结果比较'
  }
]

export const migrationProfileProtocolHint = '迁移修复需要使用 Chat Completions 协议的 Profile'

export function supportsStageProfile(
  stage: ModelProfileStage,
  profile: Pick<ModelProfile, 'wireApi'>
) {
  return stage !== 'AI_MIGRATION' || profile.wireApi === 'CHAT'
}

export function getStageStatus(
  presentation: ModelStagePresentation,
  assignment:
    Pick<ModelStageAssignment, 'agentRuntime' | 'agentRuntimeId' | 'modelProfile'> | undefined,
  currentProfile: ModelProfile | undefined
) {
  const profile = assignment?.modelProfile
  if (!profile) return { className: styles.warning, text: '未绑定模型 Profile' }
  if (!assignment?.agentRuntimeId) return { className: styles.warning, text: '未绑定 Agent 运行时' }
  if (!profile.enabled) return { className: styles.warning, text: '绑定的 Profile 已停用' }
  if (!supportsStageProfile(presentation.stage, currentProfile ?? profile)) {
    return { className: styles.warning, text: migrationProfileProtocolHint }
  }
  if (presentation.stage === 'AI_MIGRATION' && !assignment.agentRuntime?.enabled) {
    return { className: styles.warning, text: '绑定的 Agent 运行时已停用或不存在' }
  }
  if (currentProfile?.lastConnectivityStatus !== 'SUCCESS') {
    return { className: styles.warning, text: '模型 Provider 尚未通过连通性测试' }
  }
  // 迁移由独立容器中的代理执行，所绑定 Runtime 的探测结果不能代表容器兼容性。
  if (presentation.stage === 'AI_MIGRATION') {
    return { className: styles.ready, text: presentation.readyText }
  }
  const probeResult = currentProfile.agentProbeResults.find(
    (result) => result.agentRuntimeId === assignment.agentRuntimeId
  )
  if (probeResult?.agentCompatible !== true) {
    return { className: styles.warning, text: '尚未通过 Agent 兼容性测试' }
  }
  return { className: styles.ready, text: presentation.readyText }
}

export function isActiveProbeStatus(status: ModelProfileAgentProbeRunStatus | undefined) {
  return status === 'PENDING' || status === 'RUNNING'
}

export function latestAgentProbeTime(results: ModelProfileAgentProbeResult[]) {
  const timestamps = results
    .map((result) => result.finishedAt ?? result.startedAt)
    .filter((value): value is string => Boolean(value))
    .map((value) => new Date(value).getTime())
    .filter(Number.isFinite)

  return timestamps.length ? new Date(Math.max(...timestamps)).toISOString() : null
}
