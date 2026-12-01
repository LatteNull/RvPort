import { Flex } from 'antd'

import styles from '../index.module.scss'

export function AssessmentReportTitle() {
  return (
    <Flex align="center" className={styles.drawerTitle} gap={12}>
      <span className={styles.drawerTitleText}>结果评估</span>
    </Flex>
  )
}
