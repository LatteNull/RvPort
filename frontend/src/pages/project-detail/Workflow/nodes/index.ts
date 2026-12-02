import type { Node, NodeTypes } from '@xyflow/react'

import type { ProjectWorkflowStatus } from '@/types/project'

import {
  canvasGroups,
  canvasJunctions,
  canvasStagePositions,
  WORKFLOW_STAGE_HEIGHT,
  WORKFLOW_STAGE_WIDTH
} from '../canvasLayout'
import { deriveWorkflowPresentation, getWorkflowNodeHint } from '../presentation'
import { workflowStages } from '../topology'
import { PipelineStageNode, type PipelineStageNodeType } from './PipelineStageNode'
import { WorkflowAnchorNode } from './WorkflowAnchorNode'
import { WorkflowGroupNode, type WorkflowGroupNodeType } from './WorkflowGroupNode'

type WorkflowAnchorNodeType = Node<Record<string, never>, 'workflow-anchor'>

export type WorkflowNodeType =
  PipelineStageNodeType | WorkflowGroupNodeType | WorkflowAnchorNodeType

const baseStageNodes: PipelineStageNodeType[] = workflowStages.flatMap((stage) => {
  if (stage.id === 'optimize') return []
  return [
    {
      id: stage.id,
      type: 'pipeline-stage',
      position: canvasStagePositions[stage.id],
      initialWidth: WORKFLOW_STAGE_WIDTH,
      initialHeight: WORKFLOW_STAGE_HEIGHT,
      style: { width: WORKFLOW_STAGE_WIDTH, height: WORKFLOW_STAGE_HEIGHT },
      zIndex: 3,
      data: {
        flowBlocked: false,
        focused: false,
        hint: '待处理',
        title: stage.id === 'memory-order-analysis' ? '强弱内存分析' : stage.title,
        status: 'pending',
        titleOnly: stage.id === 'memory-order-analysis' || stage.id === 'floating-point-analysis'
      }
    }
  ]
})

const groupNodes: WorkflowGroupNodeType[] = canvasGroups.map((group) => ({
  id: `group-${group.id}`,
  type: 'workflow-group',
  position: { x: group.x, y: group.y },
  data: { title: group.title, tone: group.id },
  draggable: false,
  selectable: false,
  focusable: false,
  initialWidth: group.width,
  initialHeight: group.height,
  zIndex: group.id === 'recommended' ? -2 : -1,
  style: { width: group.width, height: group.height, pointerEvents: 'none' }
}))

const junctionNodes: WorkflowAnchorNodeType[] = canvasJunctions.map(({ id, x, y }) => ({
  id,
  type: 'workflow-anchor',
  position: { x: x - 2, y: y - 2 },
  data: {},
  draggable: false,
  selectable: false,
  focusable: false,
  initialWidth: 4,
  initialHeight: 4,
  zIndex: 2,
  style: { width: 4, height: 4, pointerEvents: 'none' }
}))

export function getWorkflowStageCenter(stageId?: string) {
  const position = baseStageNodes.find((stage) => stage.id === stageId)?.position
  return position
    ? { x: position.x + WORKFLOW_STAGE_WIDTH / 2, y: position.y + WORKFLOW_STAGE_HEIGHT / 2 }
    : null
}

export function getWorkflowGroupCenter(groupId?: string) {
  const group = canvasGroups.find(
    ({ id }) => id === (groupId === 'assessment' ? 'source-scan' : groupId)
  )
  return group ? { x: group.x + group.width / 2, y: group.y + group.height / 2 } : null
}

export function createWorkflowNodes(
  workflowStatus?: ProjectWorkflowStatus,
  previousNodes?: WorkflowNodeType[]
): WorkflowNodeType[] {
  const presentationByStageId = deriveWorkflowPresentation(workflowStatus)
  const factsById = new Map(workflowStatus?.stages.map((stage) => [stage.id, stage]))
  const previousById = new Map(previousNodes?.map((node) => [node.id, node]))
  const nextStageNodes = baseStageNodes.map((node) => {
    const presentation = presentationByStageId.get(node.id)
    const fact = factsById.get(node.id)
    const status = fact ? (presentation?.status ?? 'pending') : 'pending'
    const focused = workflowStatus?.currentStageId === node.id && status !== 'done'
    const flowBlocked =
      status === 'blocked' ||
      (node.id !== 'test' &&
        !!fact &&
        fact.canStart !== true &&
        (presentation?.flowBlocked ?? false))
    const ready =
      fact?.canStart === true ||
      (node.id !== 'test' &&
        fact?.canStart == null &&
        presentation?.assistStatus === 'READY' &&
        !!fact)
    // 配置入口没有任务 readiness 字段，仍可承接后端给出的待操作推荐。
    const configurable = node.id === 'project' || node.id === 'env' || node.id === 'assets'
    const recommended =
      focused &&
      status === 'pending' &&
      !flowBlocked &&
      (ready || (configurable && !!fact && fact.canStart == null))
    let hint = '待处理'
    let actionLabel: string | undefined

    if (node.id === 'archive') hint = '本次迁移结论'
    else if (node.id === 'performance-optimization') hint = '暂未接入'
    else if (node.id === 'manual') {
      hint = '按需修复'
      actionLabel = '进入修复'
    } else if (node.id === 'test-comparison') {
      hint = '比对记录'
      actionLabel = '查看'
    } else if (fact && presentation) {
      hint = getWorkflowNodeHint(node.id, presentation, fact.reasonCode, fact.canStart)
    }

    if (node.id === 'test') {
      actionLabel = '查看'
      if (status === 'pending') {
        actionLabel = fact?.canStart === true ? '配置测试' : '查看条件'
        if (fact?.canStart === false) hint = '暂不可发起'
        if (fact?.canStart == null) hint = '执行条件待确认'
      }
    }
    // 评估就绪与全局当前阶段分别取值，其他任务执行时仍可进入已就绪的评估。
    if (node.id === 'report' && status === 'pending' && ready) {
      hint = '可以开始'
      actionLabel = '进入评估'
    }

    const previousNode = previousById.get(node.id)
    if (
      previousNode?.type === 'pipeline-stage' &&
      previousNode.data.status === status &&
      previousNode.data.flowBlocked === flowBlocked &&
      previousNode.data.focused === focused &&
      previousNode.data.recommended === recommended &&
      previousNode.data.hint === hint &&
      previousNode.data.actionLabel === actionLabel
    )
      return previousNode

    return {
      ...node,
      data: { ...node.data, flowBlocked, focused, recommended, hint, status, actionLabel }
    }
  })

  if (previousNodes && nextStageNodes.every((node) => previousById.get(node.id) === node)) {
    return previousNodes
  }

  return [...groupNodes, ...junctionNodes, ...nextStageNodes]
}

export const nodeTypes = {
  'pipeline-stage': PipelineStageNode,
  'workflow-group': WorkflowGroupNode,
  'workflow-anchor': WorkflowAnchorNode
} satisfies NodeTypes
