import { BaseEdge, type EdgeProps, Position } from '@xyflow/react'

import { useWorkflowHover } from '../useWorkflowHover'
import { getEmphasizedEndpoint, getFeedbackRoute } from './routing'
import { WorkflowEdgeSignal } from './WorkflowEdgeSignal'

import styles from '../index.module.scss'

export function FeedbackEdge({
  id,
  data,
  sourceX,
  sourceY,
  targetX,
  targetY,
  markerEnd,
  style,
  label
}: EdgeProps) {
  const sourceHovered = data?.sourceHovered === true
  const targetHovered = data?.targetHovered === true
  const { sourceProgress, targetProgress } = useWorkflowHover(sourceHovered, targetHovered)
  const source = getEmphasizedEndpoint(sourceX, sourceY, Position.Top, sourceProgress)
  const target = getEmphasizedEndpoint(targetX, targetY, Position.Top, targetProgress)
  const route = getFeedbackRoute(source.x, source.y, target.x, target.y)

  return (
    <>
      <BaseEdge id={id} markerEnd={markerEnd} path={route.path} style={style} />
      <WorkflowEdgeSignal
        active
        baselineFlow
        path={route.path}
        color={style?.stroke}
      />
      {label && (
        <text className={styles.feedbackCaption} x={(source.x + target.x) / 2} y={route.laneY - 8} textAnchor="middle">
          {label}
        </text>
      )}
    </>
  )
}
