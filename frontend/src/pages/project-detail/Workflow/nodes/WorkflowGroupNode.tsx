import { memo, useContext } from 'react'
import { AimOutlined, ApartmentOutlined, ExperimentOutlined } from '@ant-design/icons'
import { Handle, type Node, type NodeProps, Position } from '@xyflow/react'

import { verificationInputOffset, type WorkflowGroupTone } from '../canvasLayout'
import { WorkflowInspectionContext } from '../WorkflowInspectionContext'

import styles from './node.module.scss'

export interface WorkflowGroupData extends Record<string, unknown> {
  title: string
  tone: WorkflowGroupTone
  relationshipFocused?: boolean
  onLocateEnvironment?: (trigger: HTMLButtonElement, keyboard: boolean) => void
}

export type WorkflowGroupNodeType = Node<WorkflowGroupData, 'workflow-group'>

function WorkflowGroupNodeComponent({ id, data }: NodeProps<WorkflowGroupNodeType>) {
  const inspectedNeighbors = useContext(WorkflowInspectionContext)
  const verification = data.tone === 'optimization-test'

  return (
    <div
      className={styles.groupNode}
      data-tone={data.tone}
      data-neighbor-highlight={inspectedNeighbors.has(id) || undefined}
      data-relationship-focused={data.relationshipFocused || undefined}
    >
      <div className={styles.groupHeading}>
        {data.tone === 'source-data' ? <ApartmentOutlined aria-hidden /> : null}
        {verification ? <ExperimentOutlined aria-hidden /> : null}
        <strong>{data.title}</strong>
        {verification ? (
          <div className={styles.prerequisite}>
            <span>共同前置</span>
            <button
              aria-label="定位共同前置：环境管理"
              className={`nodrag nopan ${styles.locateButton}`}
              type="button"
              onClick={(event) => {
                event.stopPropagation()
                data.onLocateEnvironment?.(event.currentTarget, event.detail === 0)
              }}
            >
              环境管理 <AimOutlined aria-hidden />
            </button>
          </div>
        ) : null}
      </div>
      {data.tone === 'source-scan' ? (
        <div className={styles.supplementHeading}>补充分析</div>
      ) : null}
      {verification ? (
        <Handle
          id="top"
          className={styles.groupHandle}
          position={Position.Top}
          style={{ marginLeft: verificationInputOffset }}
          type="target"
        />
      ) : null}
      {verification || data.tone === 'recommended' ? (
        <Handle
          id="artifacts"
          className={styles.groupHandle}
          position={Position.Right}
          style={{ top: verification ? 207 : 131, right: 0 }}
          type="source"
        />
      ) : null}
    </div>
  )
}

export const WorkflowGroupNode = memo(WorkflowGroupNodeComponent)
