import { type Edge, type EdgeTypes, MarkerType } from '@xyflow/react'
import type { CSSProperties } from 'react'

import { workflowPalette } from '@/theme'
import type { ProjectWorkflowStatus } from '@/types/project'
import type { SourceWorkspace } from '@/types/project/source-workspace'

import {
  assessmentJunction,
  type WorkflowEdgeDefinition,
  type WorkflowEdgeRelation,
  workflowEdges
} from '../canvasLayout'
import { deriveWorkflowPresentation } from '../presentation'
import { FeedbackEdge } from './FeedbackEdge'
import { WorkflowSmoothStepEdge } from './WorkflowSmoothStepEdge'

type EdgeState = 'active' | 'blocked' | 'complete' | 'waiting'

const requiredColors: Record<EdgeState, string> = {
  active: '#1f70ea',
  blocked: '#c4404a',
  complete: '#526a87',
  waiting: '#7488a3'
}

function edgeStyle(relation: WorkflowEdgeRelation, state: EdgeState): CSSProperties {
  return {
    stroke:
      relation === 'evidence'
        ? '#27818d'
        : relation === 'required'
          ? requiredColors[state]
          : relation === 'recommended'
            ? workflowPalette.line
            : '#155bf3',
    strokeWidth: relation === 'feedback' ? 3 : relation === 'recommended' ? 2.3 : 1.55,
    strokeDasharray: relation === 'evidence' || relation === 'feedback' ? '5 4' : undefined
  }
}

const styleByState = new Map<string, CSSProperties>()
for (const relation of ['required', 'recommended', 'evidence', 'feedback'] as const) {
  for (const state of Object.keys(requiredColors) as EdgeState[]) {
    styleByState.set(`${relation}-${state}`, edgeStyle(relation, state))
  }
}

function getRequiredState(
  edge: WorkflowEdgeDefinition,
  presentation: ReturnType<typeof deriveWorkflowPresentation>
): EdgeState {
  const source = presentation.get(edge.source)
  const target = presentation.get(edge.target)
  if (target?.status === 'done') return 'complete'
  if (target?.status === 'running') return 'active'
  if (target?.flowBlocked) return 'blocked'
  return source?.status === 'done' ? 'complete' : 'waiting'
}

export function createWorkflowEdges(
  workflowStatus?: ProjectWorkflowStatus,
  workspace?: Pick<SourceWorkspace, 'hasPendingBaseline' | 'canConfirmBaseline'>,
  previousEdges?: Edge[]
): Edge[] {
  const presentation = workflowStatus ? deriveWorkflowPresentation(workflowStatus) : undefined
  const previousById = new Map(previousEdges?.map((edge) => [edge.id, edge]))
  const definitions = workspace?.hasPendingBaseline === true
    ? workflowEdges
    : workflowEdges.filter((edge) => edge.relation !== 'feedback')
  const nextEdges = definitions.map((edge): Edge => {
    const { id, relation } = edge
    const state =
      relation === 'required' && presentation ? getRequiredState(edge, presentation) : 'waiting'
    const className = `workflow-edge workflow-edge-${relation} workflow-edge-${state}`
    const previous = previousById.get(id)
    if (previous?.className === className) return previous

    const style = styleByState.get(`${relation}-${state}`)
    const markerSize = relation === 'feedback' ? 32 : relation === 'recommended' ? 26 : 24
    return {
      id,
      source: edge.source,
      target: edge.target,
      sourceHandle: edge.sourceHandle,
      targetHandle: edge.targetHandle,
      label: edge.label,
      type: relation === 'feedback' ? 'feedback' : 'workflow-smoothstep',
      className,
      zIndex: 1,
      selectable: false,
      markerEnd:
        edge.arrow === false
          ? undefined
          : {
              color: style?.stroke,
              height: markerSize,
              width: markerSize,
              markerUnits: 'userSpaceOnUse',
              type: MarkerType.ArrowClosed
            },
      style
    }
  })
  return previousEdges?.length === nextEdges.length && nextEdges.every((edge) => previousById.get(edge.id) === edge)
    ? previousEdges
    : nextEdges
}

export function inspectWorkflowEdges(edges: Edge[], nodeId?: string, animate = true) {
  const adjacentNodeIds = new Set<string>()
  if (!nodeId) return { edges, adjacentNodeIds }

  const inspectingAnalysis = edges.some(
    ({ source, target }) => source === nodeId && target === assessmentJunction.id
  )
  const visibleEdges = edges.map((edge) => {
    const sourceHovered = edge.source === nodeId
    const targetHovered = edge.target === nodeId
    const followsAnalysis = inspectingAnalysis && edge.source === assessmentJunction.id
    const highlightAssessment = sourceHovered && edge.target === assessmentJunction.id
    const feedsReport = nodeId === 'report' && edge.target === assessmentJunction.id
    if (!sourceHovered && !targetHovered && !followsAnalysis && !feedsReport) return edge

    if (!sourceHovered) adjacentNodeIds.add(edge.source)
    if (!targetHovered) adjacentNodeIds.add(edge.target)
    return {
      ...edge,
      className: `${edge.className ?? ''} workflow-edge-inspected`,
      zIndex: followsAnalysis ? edge.zIndex : 2,
      data: {
        ...edge.data,
        // 补充分析的连线固定，由所选支路绘制到评估的完整扫光。
        sourceHovered: animate && !inspectingAnalysis && sourceHovered,
        targetHovered: animate && !inspectingAnalysis && targetHovered,
        highlightAssessment,
        sweep: animate && (!inspectingAnalysis || highlightAssessment)
      }
    }
  })
  return { edges: visibleEdges, adjacentNodeIds }
}

export const edgeTypes = {
  feedback: FeedbackEdge,
  'workflow-smoothstep': WorkflowSmoothStepEdge
} satisfies EdgeTypes
