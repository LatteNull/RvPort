import { type CSSProperties, Fragment } from 'react'
import type { XYPosition } from '@xyflow/react'

import styles from './WorkflowEdgeSignal.module.scss'

export function WorkflowEdgeSignal({
  path,
  color,
  active,
  baselineFlow,
  arrival
}: {
  path: string
  color?: string
  baselineFlow?: boolean
  active: boolean
  arrival?: XYPosition
}) {
  const stroke = color ?? '#155bf3'
  return (
    <Fragment>
      {arrival ? (
        <path aria-hidden="true" className={styles.trace} d={path} stroke={stroke} />
      ) : null}
      <g
        aria-hidden="true"
        className={styles.sweep}
        data-baseline-flow={baselineFlow || undefined}
        data-sweeping={active || undefined}
        data-single-pass={Boolean(arrival) || undefined}
        style={{ '--workflow-sweep-color': stroke } as CSSProperties}
      >
        <path className={styles.halo} d={path} pathLength={100} />
        <path className={styles.band} d={path} pathLength={100} />
        <path className={styles.core} d={path} pathLength={100} />
        {arrival ? (
          <g className={styles.arrival} transform={`translate(${arrival.x} ${arrival.y})`}>
            <path className={styles.arrivalRim} d="M -14 0 H 14" />
            <circle className={styles.arrivalPort} r="4" />
          </g>
        ) : null}
      </g>
    </Fragment>
  )
}
