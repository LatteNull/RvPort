import { Fragment } from 'react'
import { BaseEdge, EdgeLabelRenderer, type EdgeProps, Position } from '@xyflow/react'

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
  const onResubmitSource = data?.onResubmitSource

  return (
    <Fragment>
      <BaseEdge id={id} markerEnd={markerEnd} path={route.path} style={style} />
      <WorkflowEdgeSignal
        active={sourceHovered || targetHovered}
        path={route.path}
        color={style?.stroke}
      />
      {label ? (
        <EdgeLabelRenderer>
          <div
            className={styles.feedbackLabelPosition}
            style={{
              transform: `translate(${route.labelX}px, ${route.laneY}px) translate(-50%, calc(-100% - 8px))`
            }}
          >
            {typeof onResubmitSource === 'function' ? (
              <button
                className={`nodrag nopan ${styles.feedbackLabel}`}
                type="button"
                onClick={(event) => {
                  event.stopPropagation()
                  onResubmitSource()
                }}
              >
                {String(label)}
              </button>
            ) : (
              <span className={styles.feedbackLabel}>{String(label)}</span>
            )}
          </div>
        </EdgeLabelRenderer>
      ) : null}
    </Fragment>
  )
}
