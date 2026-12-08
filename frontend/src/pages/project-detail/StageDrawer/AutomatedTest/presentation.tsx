import { Tag } from 'antd'

import { getTaskStatusPresentation } from '@/utils/display'

import { comparisonOutcomes } from '../utils/comparisonPresentation'

import styles from './index.module.scss'

export function renderTestStatusTag(status?: string) {
  const { color, label } = getTaskStatusPresentation(status, { fallbackLabel: '未运行' })
  return (
    <Tag className={styles.statusTag} color={color}>
      {label}
    </Tag>
  )
}

export function renderComparisonStatusTag(status?: string) {
  const presentation: Record<string, { color?: string; label: string }> = {
    PENDING: { color: 'processing', label: '等待比较' },
    QUEUED: { color: 'processing', label: '等待比较' },
    RUNNING: { color: 'processing', label: '比较中' },
    SUCCEEDED: { color: 'success', label: '已完成' },
    FAILED: { color: 'error', label: '比较失败' },
    UNAVAILABLE: { label: '暂不可比较' }
  }
  const item = comparisonOutcomes[status ?? ''] ?? presentation[status ?? '']
  return (
    <Tag className={styles.statusTag} color={item?.color}>
      {item?.label ?? status ?? '等待比较'}
    </Tag>
  )
}

export function renderTestRiskTag(riskLevel?: string | null) {
  const presentation: Record<string, { color?: string; label: string }> = {
    CRITICAL: { color: 'error', label: '严重' },
    HIGH: { color: 'error', label: '高' },
    MEDIUM: { color: 'warning', label: '中' },
    LOW: { color: 'success', label: '低' },
    INFO: { color: 'processing', label: '提示' },
    NONE: { color: 'success', label: '无风险' }
  }
  const item = presentation[riskLevel ?? '']
  return riskLevel ? (
    <Tag className={styles.statusTag} color={item?.color}>
      {item?.label ?? riskLevel}
    </Tag>
  ) : null
}
