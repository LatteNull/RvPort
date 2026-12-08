import { useContext } from 'react'
import { createPortal } from 'react-dom'
import { Link } from 'react-router'
import { DownOutlined } from '@ant-design/icons'
import { Button, Dropdown } from 'antd'

import { projectAssessmentPath, projectViewPath } from '../../projectView'
import { MigrationHeaderSlot } from '../MigrationHeaderSlot'

import styles from './MigrationProjectActions.module.scss'

export default function MigrationProjectActions({
  projectId,
  showAssessment,
  allowRegenerate
}: {
  projectId: string
  allowRegenerate: boolean
  showAssessment: boolean
}) {
  const slot = useContext(MigrationHeaderSlot)
  const links = [
    ...(showAssessment ? [{ label: '查看当前评估', to: projectAssessmentPath(projectId) }] : []),
    ...(allowRegenerate
      ? [{ label: '重新生成评估', to: projectAssessmentPath(projectId, 'regenerate') }]
      : []),
    { label: '性能优化', to: projectViewPath(projectId, 'workflow', 'performance-optimization') }
  ]
  const items = links.map(({ label, to }) => ({
    key: to,
    label: (
      <Link key={to} to={to}>
        {label}
      </Link>
    )
  }))
  const navigation = (
    <nav aria-label="迁移相关操作" className={styles.actions}>
      <div className={styles.links}>{items.map((item) => item.label)}</div>
      <div className={styles.more}>
        <Dropdown trigger={['click']} menu={{ items }}>
          <Button type="text">
            更多 <DownOutlined aria-hidden />
          </Button>
        </Dropdown>
      </div>
    </nav>
  )
  return slot === undefined ? navigation : slot && createPortal(navigation, slot)
}
