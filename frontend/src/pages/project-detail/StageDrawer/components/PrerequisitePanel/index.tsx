import { LinkOutlined } from '@ant-design/icons'
import { Tooltip } from 'antd'
import type { ReactNode } from 'react'

import StageStartNotice from '../StageStartNotice'
import type { StageStateAction } from '../StageStateNotice'

export interface PrerequisitePanelItem {
  ready: boolean
  actionLabel?: string
  href?: string | null
  key: string
  label: string
  onAction?: () => void
  value: ReactNode
  valueTitle?: ReactNode
}

interface PrerequisitePanelProps {
  description?: string
  items: PrerequisitePanelItem[]
  ready: boolean
  readyAction?: StageStateAction
  title: string
}

export default function PrerequisitePanel({
  description,
  items,
  ready,
  readyAction,
  title
}: PrerequisitePanelProps) {
  return (
    <StageStartNotice
      title={title}
      description={description}
      ready={ready}
      primaryAction={ready ? readyAction : undefined}
      prerequisites={items.map((item) => ({
        ...item,
        value:
          item.href || item.valueTitle ? (
            <Tooltip title={item.valueTitle}>
              {item.href ? (
                <a href={item.href} rel="noreferrer" target="_blank">
                  {item.value} <LinkOutlined aria-hidden />
                </a>
              ) : (
                <span>{item.value}</span>
              )}
            </Tooltip>
          ) : (
            item.value
          ),
        action:
          item.actionLabel && item.onAction
            ? { label: item.actionLabel, onClick: item.onAction }
            : undefined
      }))}
    />
  )
}
