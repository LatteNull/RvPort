import {
  CheckCircleOutlined,
  ExclamationCircleOutlined,
  InfoCircleOutlined,
  LoadingOutlined
} from '@ant-design/icons'

import type { ProjectTestComparison } from '@/types/project'

export const comparisonOutcomes: Record<
  string,
  { color?: string; headline: string; label: string; tone: string }
> = {
  EQUIVALENT: {
    color: 'success',
    headline: '双端测试结果等价',
    label: '结果等价',
    tone: 'success'
  },
  DIFFERENT_ACCEPTABLE: {
    color: 'warning',
    headline: '双端测试结果存在可接受差异',
    label: '差异可接受',
    tone: 'warning'
  },
  DIFFERENT_BLOCKING: {
    color: 'error',
    headline: '双端测试结果存在阻断性差异',
    label: '阻断性差异',
    tone: 'error'
  },
  INCONCLUSIVE: {
    color: 'warning',
    headline: '暂无法得出一致性结论',
    label: '暂无法判断',
    tone: 'neutral'
  },
  CONSISTENT: {
    color: 'success',
    headline: '双端测试结果一致',
    label: '结果一致',
    tone: 'success'
  },
  INCONSISTENT: {
    color: 'warning',
    headline: '双端测试结果存在差异',
    label: '存在差异',
    tone: 'warning'
  }
}

export function getComparisonPresentation(comparison?: ProjectTestComparison) {
  if (comparison?.status === 'FAILED') {
    return { headline: '测试结果对比失败', icon: <ExclamationCircleOutlined />, tone: 'error' }
  }
  const status = comparison?.overallStatus ?? comparison?.status
  const outcome = comparisonOutcomes[status ?? '']
  if (outcome) {
    return {
      headline: outcome.headline,
      icon:
        outcome.tone === 'success' ? (
          <CheckCircleOutlined />
        ) : outcome.tone === 'neutral' ? (
          <InfoCircleOutlined />
        ) : (
          <ExclamationCircleOutlined />
        ),
      tone: outcome.tone
    }
  }
  if (status === 'SUCCEEDED') {
    return { headline: '比对已完成', icon: <CheckCircleOutlined />, tone: 'success' }
  }
  if (status === 'UNAVAILABLE') {
    return { headline: '本批次暂无可用的比对结论', icon: <InfoCircleOutlined />, tone: 'neutral' }
  }
  if (status === 'RUNNING' || status === 'QUEUED' || status === 'PENDING') {
    return { headline: '正在生成对比结论', icon: <LoadingOutlined />, tone: 'processing' }
  }
  return { headline: '等待双端测试结果', icon: <InfoCircleOutlined />, tone: 'neutral' }
}

export function getComparisonSummary(comparison: ProjectTestComparison) {
  if (comparison.status === 'FAILED') return '对比任务执行失败，请刷新信息或重新运行自动化测试。'
  return (
    comparison.summary ??
    comparison.unavailableMessage ??
    (comparison.status === 'SUCCEEDED' ? '本批次没有提供结论摘要。' : '比较结果等待生成。')
  )
}
