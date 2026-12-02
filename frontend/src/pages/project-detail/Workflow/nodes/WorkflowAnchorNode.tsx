import { Handle, Position } from '@xyflow/react'

import styles from './node.module.scss'

export function WorkflowAnchorNode() {
  return (
    <div className={styles.anchorNode}>
      <Handle className={styles.groupHandle} type="target" position={Position.Left} />
      <Handle className={styles.groupHandle} type="source" position={Position.Right} />
    </div>
  )
}
