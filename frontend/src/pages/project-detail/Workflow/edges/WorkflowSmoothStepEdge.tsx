import { Fragment } from 'react'
import { BaseEdge, type EdgeProps, Position } from '@xyflow/react'

import { assessmentInputPort } from '../canvasLayout'
import { useWorkflowHover } from '../useWorkflowHover'
import {
  getAssessmentSweepPath,
  getEmphasizedEndpoint,
  getWorkflowEdgeLabel,
  getWorkflowEdgePath
} from './routing'
import { WorkflowEdgeSignal } from './WorkflowEdgeSignal'

export function WorkflowSmoothStepEdge({
  data,
  id,
  label,
  markerEnd,
  sourcePosition = Position.Right,
  sourceX,
  sourceY,
  style,
  targetPosition = Position.Left,
  targetX,
  targetY
}: EdgeProps) {
  const sourceHovered = data?.sourceHovered === true
  const targetHovered = data?.targetHovered === true
  const highlightAssessment = data?.highlightAssessment === true
  const sweepActive = data?.sweep ?? (sourceHovered || targetHovered)
  const { sourceProgress, targetProgress } = useWorkflowHover(sourceHovered, targetHovered)
  const source = getEmphasizedEndpoint(sourceX, sourceY, sourcePosition, sourceProgress)
  const target = getEmphasizedEndpoint(targetX, targetY, targetPosition, targetProgress)
  const path = getWorkflowEdgePath(id, {
    sourcePosition,
    sourceX: source.x,
    sourceY: source.y,
    targetPosition,
    targetX: target.x,
    targetY: target.y
  })
  const labelPosition = getWorkflowEdgeLabel(id, source.x, source.y, target.x, target.y)

  return (
    <Fragment>
      <BaseEdge id={id} markerEnd={markerEnd} path={path} style={style} />
      <WorkflowEdgeSignal
        key={highlightAssessment ? 'assessment' : 'edge'}
        active={sweepActive === true}
        path={highlightAssessment ? getAssessmentSweepPath(sourceX, sourceY) : path}
        color={style?.stroke}
        arrival={highlightAssessment ? assessmentInputPort : undefined}
      />
      {label ? (
        <text
          className="workflow-edge-label"
          fill="#176574"
          fontSize="15"
          textAnchor={labelPosition.anchor}
          x={labelPosition.x}
          y={labelPosition.y}
        >
          {String(label)}
        </text>
      ) : null}
    </Fragment>
  )
}
