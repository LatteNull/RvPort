import type { ProjectStagePrerequisite } from '@/types/project'

import type { StageStatePrerequisite } from './components/StageStateNotice'

const conditions: Record<string, [string, string?, string?]> = {
  SOURCE_BASELINE: ['分析基线', 'assets', '源码管理'],
  SPECIALIZED_ANALYSIS_EVIDENCE: ['专项分析证据'],
  ACTIVE_SOURCE: ['当前源码', 'assets', '源码管理'],
  SOURCE_ENVIRONMENT: ['x86 源环境', 'env', '环境管理'],
  TARGET_ENVIRONMENT: ['RISC-V 目标环境', 'env', '环境管理'],
  X86_BUILD: ['x86 构建', 'x86-build', 'x86 构建'],
  BUILD_VALIDATION: ['构建验证', 'build', '构建验证'],
  KB_SCAN: ['知识库扫描', 'kb', '知识库扫描'],
  DEPENDENCY_ANALYSIS: ['依赖分析', 'rv-dependency-analysis', '依赖分析'],
  MEMORY_ORDER_ANALYSIS: ['强弱内存序分析', 'memory-order-analysis', '强弱内存序分析'],
  FLOATING_POINT_ANALYSIS: ['浮点精度扫描', 'floating-point-analysis', '浮点精度扫描'],
  INCLUDED_FINDINGS: ['报告输入', 'kb', '问题纳入'],
  ARCHIVE_CANDIDATES: ['可归档内容'],
  SPECIALIZED_ANALYZER: ['分析工具']
}
const statuses = {
  SATISFIED: '已满足',
  MISSING: '未满足',
  RUNNING: '进行中',
  FAILED: '失败',
  STALE: '已过期',
  UNAVAILABLE: '不可用'
}
const buildStatuses = {
  SATISFIED: '已完成',
  MISSING: '尚无成功构建',
  RUNNING: 'x86 正在构建',
  FAILED: 'x86 构建失败',
  STALE: '需针对当前版本重新构建',
  UNAVAILABLE: '构建不可用'
}

export function isBlockingPrerequisite(item: ProjectStagePrerequisite) {
  return item.required !== false && item.status !== 'SATISFIED'
}

export function presentPrerequisites(
  prerequisites: (ProjectStagePrerequisite | undefined)[],
  onStageChange?: (stageId: string) => void
): StageStatePrerequisite[] {
  return prerequisites.flatMap((item) => {
    if (!item) return []
    const ready = item.status === 'SATISFIED'
    const archiveCandidates = item.key === 'ARCHIVE_CANDIDATES'
    const needsArchiveSource =
      archiveCandidates && !ready && item.reasonCode === 'ACTIVE_SOURCE_MISSING'
    const [label, target, action] = conditions[needsArchiveSource ? 'ACTIVE_SOURCE' : item.key] ?? [
      item.key
    ]
    let value = item.key === 'X86_BUILD' ? buildStatuses[item.status] : statuses[item.status]
    if (item.key === 'SPECIALIZED_ANALYSIS_EVIDENCE' && item.status === 'MISSING') {
      value = '暂无专项分析证据'
    }
    if (archiveCandidates) {
      if (needsArchiveSource) value = '请先配置源码'
      else if (ready) {
        const count = item.details.count
        value = typeof count === 'number' && count > 0 ? `有 ${count} 项可归档` : '有可归档产物'
      } else if (item.status === 'MISSING') value = '当前版本暂无可归档产物'
    }
    return [
      {
        key: item.key,
        label: item.required === false ? `${label}（可选增强）` : label,
        optional: item.required === false,
        ready,
        value,
        action:
          !ready && target && onStageChange
            ? {
                label: target === 'x86-build' ? '前往 x86 构建' : `前往${action}`,
                onClick: () => onStageChange(target)
              }
            : undefined
      }
    ]
  })
}

export function isStageActive(status?: string | null) {
  return Boolean(status && ['PENDING', 'QUEUED', 'RUNNING'].includes(status))
}

export function resolveOverviewState(facts: {
  loading: boolean
  error: boolean
  hasData: boolean
  ready: boolean
  status?: string | null
  freshness?: string
  submitting?: boolean
  hasResult: boolean
}) {
  if (!facts.hasData && facts.loading) return 'loading'
  if (!facts.hasData && facts.error) return 'request-error'
  if (!facts.ready) return 'blocked'
  if (facts.submitting) return 'submitted'
  if (isStageActive(facts.status)) return 'running'
  if (facts.freshness === 'STALE' || facts.freshness === 'EMPTY' || !facts.status) return 'ready'
  if (['FAILED', 'CANCELLED', 'TIMEOUT'].includes(facts.status)) return 'failed'
  return facts.hasResult ? 'result' : 'syncing'
}
