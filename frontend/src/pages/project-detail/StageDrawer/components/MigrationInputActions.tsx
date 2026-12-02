import type { QueryKey } from '@tanstack/react-query'
import { Button, Flex, Tag } from 'antd'

import type {
  ProjectMigrationInputSourceType,
  ProjectMigrationInputStatus
} from '@/types/project/migration-input'

import { projectViewPath } from '../../projectView'

import styles from './MigrationInputActions.module.scss'
import tableButtons from '@/styles/tableButtons.module.scss'

interface ReportReviewLinkProps {
  initialStatus?: ProjectMigrationInputStatus
  invalidateQueryKeys?: QueryKey[]
  migrationInputRefId?: string | null
  projectId: string
  presentation?: 'footer' | 'row'
  sourceRefId?: string
  sourceRevisionId?: string
  sourceType?: ProjectMigrationInputSourceType
}

// 来源阶段只展示扫描事实。报告条目的处置统一在结果评估草稿中完成。
export function MigrationInputStatusTag({
  status
}: {
  status?: ProjectMigrationInputStatus | null
}) {
  return (
    <Tag>
      {status === 'CONFIRMED'
        ? '历史纳入状态'
        : status === 'EXCLUDED'
          ? '历史排除状态'
          : '报告中复核'}
    </Tag>
  )
}

export function MigrationInputActions({ projectId, presentation = 'row' }: ReportReviewLinkProps) {
  return (
    <Button
      className={presentation === 'row' ? tableButtons.textButton : undefined}
      href={projectViewPath(projectId, 'steps', 'report')}
      size={presentation === 'row' ? 'small' : 'middle'}
      type={presentation === 'row' ? 'link' : 'default'}
    >
      前往结果评估复核
    </Button>
  )
}

export function MigrationInputDetailFooter({
  projectId,
  status,
  pendingVerification
}: Omit<ReportReviewLinkProps, 'initialStatus' | 'presentation'> & {
  status?: ProjectMigrationInputStatus | null
  pendingVerification?: boolean
}) {
  return (
    <Flex align="center" className={styles.detailFooter} justify="flex-end">
      <div className={styles.detailFooterStatus}>
        <span>报告复核</span>
        <MigrationInputStatusTag status={status} />
        {pendingVerification ? <Tag color="warning">待核实</Tag> : null}
      </div>
      <MigrationInputActions projectId={projectId} presentation="footer" />
    </Flex>
  )
}
