import {
  CheckCircleFilled,
  ClockCircleOutlined,
  CloseCircleFilled,
  DisconnectOutlined,
  ExclamationCircleFilled,
  FileAddOutlined,
  InfoCircleFilled,
  Loading3QuartersOutlined,
  SearchOutlined
} from '@ant-design/icons'
import { Button, Flex, Popconfirm } from 'antd'
import clsx from 'clsx'
import type { ReactNode } from 'react'

import { workflowPaletteStyle } from '@/theme'

import PrerequisiteIcon from './PrerequisiteIcon'

import styles from './index.module.scss'

export type StageStateVariant =
  | 'prerequisite'
  | 'ready'
  | 'waiting'
  | 'unavailable'
  | 'filtered'
  | 'empty'
  | 'processing'
  | 'partial'
  | 'execution-error'
  | 'request-error'

export interface StageStateAction {
  href?: string
  confirmation?: {
    cancelText?: string
    description?: ReactNode
    okText?: string
    title: ReactNode
  }
  disabled?: boolean
  label: string
  loading?: boolean
  onClick: () => void
  type?: 'default' | 'link'
}

function StateActionButton({
  action,
  primary = false,
  size
}: {
  action: StageStateAction
  primary?: boolean
  size?: 'small'
}) {
  const button = (
    <Button
      href={action.href}
      disabled={action.disabled}
      loading={action.loading}
      size={size}
      type={primary ? 'primary' : action.type}
      onClick={action.confirmation ? undefined : action.onClick}
    >
      {action.label}
    </Button>
  )

  return action.confirmation ? (
    <Popconfirm
      cancelText={action.confirmation.cancelText}
      description={action.confirmation.description}
      okButtonProps={{ loading: action.loading }}
      okText={action.confirmation.okText}
      title={action.confirmation.title}
      onConfirm={action.onClick}
    >
      {button}
    </Popconfirm>
  ) : (
    button
  )
}

export interface StageStatePrerequisite {
  hint?: string
  action?: StageStateAction
  key: string
  label: string
  optional?: boolean
  ready: boolean
  value: ReactNode
}

function ConditionList({
  items,
  optional = false
}: {
  items: StageStatePrerequisite[]
  optional?: boolean
}) {
  if (!items.length) return null
  return (
    <div className={styles.prerequisites} data-supporting={optional || undefined}>
      {items.map((prerequisite) => (
        <div
          className={styles.prerequisite}
          data-optional={prerequisite.optional === true}
          data-ready={prerequisite.ready}
          key={prerequisite.key}
        >
          <PrerequisiteIcon ready={prerequisite.ready} optional={prerequisite.optional} />
          <div className={styles.prerequisiteCopy}>
            <span>{prerequisite.label}</span>
            <strong>{prerequisite.value}</strong>
            {prerequisite.hint && <small>{prerequisite.hint}</small>}
          </div>
          {prerequisite.action ? (
            <StateActionButton action={{ ...prerequisite.action, type: 'link' }} size="small" />
          ) : null}
        </div>
      ))}
    </div>
  )
}

interface StageStateNoticeProps {
  align?: 'center' | 'start'
  beforeActions?: ReactNode
  className?: string
  compact?: boolean
  description?: string
  details?: ReactNode
  footer?: ReactNode
  headerAction?: ReactNode
  embedded?: boolean
  prerequisites?: StageStatePrerequisite[]
  primaryAction?: StageStateAction
  primaryActionInHeader?: boolean
  secondaryActions?: StageStateAction[]
  title: ReactNode
  variant: StageStateVariant
  startup?: boolean
  workflowPhase?: boolean
}

const variantPresentation = {
  prerequisite: { Icon: ExclamationCircleFilled, tone: 'warning' },
  ready: { Icon: CheckCircleFilled, tone: 'success' },
  waiting: { Icon: ClockCircleOutlined, tone: 'neutral' },
  unavailable: { Icon: InfoCircleFilled, tone: 'neutral' },
  filtered: { Icon: SearchOutlined, tone: 'neutral' },
  empty: { Icon: FileAddOutlined, tone: 'neutral' },
  processing: { Icon: Loading3QuartersOutlined, tone: 'processing' },
  partial: { Icon: ExclamationCircleFilled, tone: 'warning' },
  'execution-error': { Icon: CloseCircleFilled, tone: 'error' },
  'request-error': { Icon: DisconnectOutlined, tone: 'error' }
} as const

export default function StateNotice({
  align = 'center',
  beforeActions,
  className,
  compact = false,
  description,
  details,
  footer,
  headerAction,
  embedded = false,
  prerequisites = [],
  primaryAction,
  primaryActionInHeader = false,
  secondaryActions = [],
  title,
  variant,
  startup = false,
  workflowPhase = false
}: StageStateNoticeProps) {
  const { Icon, tone } = variantPresentation[variant]
  const hasActions = Boolean((primaryAction && !primaryActionInHeader) || secondaryActions.length)

  return (
    <section
      aria-label={startup && typeof title === 'string' ? title : undefined}
      aria-live={variant === 'processing' ? 'polite' : undefined}
      className={clsx(
        styles.notice,
        embedded && styles.embedded,
        (startup || align === 'start') && styles.start,
        (startup || compact) && styles.compact,
        workflowPhase && !startup && styles.workflowPhase,
        className
      )}
      data-tone={tone}
      data-variant={variant}
      role="status"
      style={workflowPhase ? workflowPaletteStyle : undefined}
    >
      <div className={styles.statusMark}>
        <Icon aria-hidden className={styles.icon} />
      </div>
      <div className={styles.copy}>
        {workflowPhase || startup ? <h3>{title}</h3> : <strong>{title}</strong>}
        {description ? <span>{description}</span> : null}
        {details ? <div className={styles.details}>{details}</div> : null}
      </div>
      {headerAction || (primaryActionInHeader && primaryAction) ? (
        <div className={styles.headerAction}>
          {primaryActionInHeader && primaryAction ? (
            <StateActionButton action={primaryAction} primary />
          ) : null}
          {headerAction}
        </div>
      ) : null}
      <ConditionList items={prerequisites.filter((item) => !item.optional)} />
      <ConditionList items={prerequisites.filter((item) => item.optional)} optional />
      {beforeActions ? <div className={styles.beforeActions}>{beforeActions}</div> : null}
      {hasActions ? (
        <Flex className={styles.actions} gap={8} justify={align} wrap>
          {primaryAction && !primaryActionInHeader ? (
            <StateActionButton action={primaryAction} primary />
          ) : null}
          {secondaryActions.map((action) => (
            <StateActionButton action={action} key={action.label} />
          ))}
        </Flex>
      ) : null}
      {footer ? <div className={styles.footer}>{footer}</div> : null}
    </section>
  )
}
