import { CheckCircleFilled, ExclamationCircleFilled, MinusCircleOutlined } from '@ant-design/icons'

import styles from './index.module.scss'

export default function PrerequisiteIcon({
  ready,
  optional = false
}: {
  ready: boolean
  optional?: boolean
}) {
  if (ready) return <CheckCircleFilled aria-hidden className={styles.satisfiedIcon} />
  if (optional) return <MinusCircleOutlined aria-hidden className={styles.optionalIcon} />
  return <ExclamationCircleFilled aria-hidden className={styles.requiredIcon} />
}
