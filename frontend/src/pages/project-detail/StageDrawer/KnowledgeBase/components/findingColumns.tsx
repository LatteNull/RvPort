import { Button, Tooltip } from 'antd'
import type { ColumnsType } from 'antd/es/table'

import EllipsisText from '@/components/EllipsisText'
import type { ProjectKnowledgeBaseFinding } from '@/types/project/knowledge-base'

import { renderFindingStatusTag, renderSeverityTag } from '../../components/FindingDetail/tags'
import { backendPendingText } from '../presentation'

import styles from '../index.module.scss'
import tableButtons from '@/styles/tableButtons.module.scss'

export function findingColumns(
  onOpenFinding: (id: string) => void
): ColumnsType<ProjectKnowledgeBaseFinding> {
  return [
    {
      title: '文件',
      dataIndex: 'filePath',
      fixed: 'left',
      width: 168,
      render: (value: string | null, record) => (
        <Tooltip title={value || backendPendingText}>
          <Button
            className={`${tableButtons.textButton} ${styles.tableLink}`}
            type="link"
            onClick={() => onOpenFinding(record.id)}
          >
            {value || backendPendingText}
          </Button>
        </Tooltip>
      )
    },
    {
      title: '风险',
      dataIndex: 'severity',
      fixed: 'left',
      width: 88,
      render: renderSeverityTag
    },
    { title: '行号', dataIndex: 'lineStart', width: 80 },
    {
      title: '说明',
      dataIndex: 'description',
      width: 240,
      render: (value: string) => <EllipsisText>{value}</EllipsisText>
    },
    {
      title: '建议',
      dataIndex: 'suggestion',
      width: 260,
      render: (value: string) => <EllipsisText>{value}</EllipsisText>
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 112,
      render: renderFindingStatusTag
    }
  ]
}
