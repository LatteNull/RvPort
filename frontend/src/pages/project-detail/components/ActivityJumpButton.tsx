import { ArrowDownOutlined } from '@ant-design/icons'
import { Button, Tooltip } from 'antd'

import styles from './ActivityJumpButton.module.scss'

export default function ActivityJumpButton({ active, onClick }: { active: boolean; onClick: () => void }) {
  return (
    <Tooltip title="回到最新">
      <Button
        aria-label="回到最新"
        shape="circle"
        onClick={onClick}
        icon={active ? (
          <span className={styles.activityDots} aria-hidden>
            <i />
            <i />
            <i />
          </span>
        ) : <ArrowDownOutlined aria-hidden />}
      />
    </Tooltip>
  )
}
