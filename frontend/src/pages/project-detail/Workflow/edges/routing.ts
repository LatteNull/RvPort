import { getSmoothStepPath, Position } from '@xyflow/react'

import {
  assessmentInputPort,
  assessmentJunction,
  canvasStagePositions,
  WORKFLOW_STAGE_HEIGHT,
  WORKFLOW_STAGE_WIDTH,
  workflowEdges
} from '../canvasLayout'

type StepOptions = Parameters<typeof getSmoothStepPath>[0]

const routesById = new Map(workflowEdges.map((edge) => [edge.id, edge.route]))
const analysisEnhancementY = 449
const assessmentBusStart =
  canvasStagePositions['rv-dependency-analysis'].x + WORKFLOW_STAGE_WIDTH / 2

function assessmentTail(reportX: number, reportY: number) {
  return `H ${assessmentJunction.x} V 333 H ${reportX} V ${reportY}`
}

export function getAssessmentSweepPath(sourceX: number, sourceY: number) {
  return `M ${sourceX} ${sourceY} V ${assessmentJunction.y} ${assessmentTail(assessmentInputPort.x, assessmentInputPort.y)}`
}

export function getWorkflowStepPath(options: StepOptions) {
  const gap = options.targetX - options.sourceX
  // 缩小窄间距连线的端点偏移，避免竖线中部折返。
  const offset =
    options.sourcePosition === Position.Right && options.targetPosition === Position.Left && gap > 0
      ? Math.min(20, gap / 2)
      : 20
  return getSmoothStepPath({ ...options, offset, borderRadius: 5 })[0]
}

export function getEmphasizedEndpoint(x: number, y: number, position: Position, progress: number) {
  const dx = WORKFLOW_STAGE_WIDTH * 0.05 * progress
  const dy = WORKFLOW_STAGE_HEIGHT * 0.05 * progress
  switch (position) {
    case Position.Left:
      return { x: x - dx, y }
    case Position.Right:
      return { x: x + dx, y }
    case Position.Top:
      return { x, y: y - dy }
    case Position.Bottom:
      return { x, y: y + dy }
  }
}

export function getWorkflowEdgePath(id: string, options: StepOptions) {
  const { sourceX: sx, sourceY: sy, targetX: tx, targetY: ty } = options
  switch (routesById.get(id)) {
    case 'analysis-source':
      return `M ${sx} ${sy} V 365 H ${tx} V ${ty}`
    case 'analysis-fork':
      return `M ${sx} ${sy} H 579 V 458 H ${tx} V ${ty}`
    case 'analysis-enhancement':
      return `M ${sx} ${sy} H 566 V ${analysisEnhancementY} H ${tx} V ${ty}`
    case 'scan-enhancement':
      return `M ${sx} ${sy} V 330 H ${tx} V ${ty}`
    case 'analysis-result':
      return `M ${sx} ${sy} V ${assessmentJunction.y}`
    case 'assessment-input':
      return `M ${assessmentBusStart} ${assessmentJunction.y} ${assessmentTail(tx, ty)}`
    case 'archive-input':
      return `M ${sx} ${sy} H ${tx} V ${ty}`
    case 'verification-result':
      // 与迁移修复卡片共用同一纵轴，忽略不同缩放下端口测量的亚像素误差。
      return `M ${sx} ${sy} V ${ty}`
    default:
      return getWorkflowStepPath(options)
  }
}

export function getWorkflowEdgeLabel(id: string, sx: number, sy: number, tx: number, ty: number) {
  switch (id) {
    case 'x86-build-kb':
      return { x: (sx + tx) / 2, y: 319, anchor: 'middle' as const }
    case 'x86-build-floating-point-analysis':
      return {
        x: (canvasStagePositions['memory-order-analysis'].x + WORKFLOW_STAGE_WIDTH / 2 + tx) / 2,
        y: analysisEnhancementY - 16,
        anchor: 'middle' as const
      }
    case 'assessment-input-report':
      return { x: sx - 12, y: 356, anchor: 'end' as const }
    case 'manual-verification':
      return { x: sx + 12, y: (sy + ty) / 2 + 6, anchor: 'start' as const }
    case 'archive-input-archive':
      return { x: sx - 12, y: sy + 4, anchor: 'end' as const }
    default:
      return { x: (sx + tx) / 2, y: (sy + ty) / 2 - 8, anchor: 'middle' as const }
  }
}

export function getFeedbackRoute(
  sourceX: number,
  sourceY: number,
  targetX: number,
  targetY: number
) {
  const laneY = Math.min(sourceY, targetY) - 62
  return {
    path: `M ${sourceX} ${sourceY} V ${laneY} H ${targetX} V ${targetY}`,
    laneY
  }
}
