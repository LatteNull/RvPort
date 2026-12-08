import { describe, expect, it } from 'vitest'

import type { ProjectWorkflowStageStatus, ProjectWorkflowStatus } from '@/types/project'

import { createWorkflowEdges, inspectWorkflowEdges } from './edges'
import { createWorkflowNodes } from './nodes'
import { getWorkflowStageData } from './stageData'

function status(
  stages: ProjectWorkflowStageStatus[],
  currentStageId = 'report'
): ProjectWorkflowStatus {
  return { projectId: 'p1', currentStageId, stages, activeEdgeIds: [], updatedAt: '' }
}

describe('Workflow presentation models', () => {
  it('retains real state and unchanged node identity across updates', () => {
    const first = createWorkflowNodes(
      status([
        { id: 'assets', status: 'DONE' },
        { id: 'env', status: 'PENDING' }
      ])
    )
    const second = createWorkflowNodes(
      status([
        { id: 'assets', status: 'DONE' },
        { id: 'env', status: 'RUNNING' }
      ]),
      first
    )
    expect(second.find(({ id }) => id === 'assets')).toBe(first.find(({ id }) => id === 'assets'))
    expect(second.find(({ id }) => id === 'env')).toMatchObject({ data: { status: 'running' } })
    expect(second.find(({ id }) => id === 'kb')).toMatchObject({ data: { status: 'pending' } })
  })

  it('uses the backend report recommendation without requiring supplemental analysis completion', () => {
    const current = status([
      { id: 'report', status: 'PENDING', canStart: true },
      { id: 'rv-dependency-analysis', status: 'BLOCKED' }
    ])
    expect(createWorkflowNodes(current).find(({ id }) => id === 'report')).toMatchObject({
      data: { focused: true, flowBlocked: false, actionLabel: '进入评估' }
    })
    expect(
      createWorkflowNodes(status([{ id: 'report', status: 'PENDING', canStart: false }])).find(
        ({ id }) => id === 'report'
      )?.data.actionLabel
    ).toBeUndefined()
  })

  it('offers a ready report while another stage is current', () => {
    const current = status(
      [
        { id: 'manual', status: 'RUNNING' },
        { id: 'report', status: 'PENDING', canStart: true }
      ],
      'manual'
    )
    expect(createWorkflowNodes(current).find(({ id }) => id === 'report')).toMatchObject({
      data: { actionLabel: '进入评估', focused: false, hint: '可以开始' }
    })
  })

  it('keeps optional entrances usable and preserves downstream domain boundaries', () => {
    const current = status([
      { id: 'build', status: 'BLOCKED' },
      { id: 'test', status: 'PENDING', canStart: false }
    ])
    const nodes = createWorkflowNodes(current)
    expect(nodes.find(({ id }) => id === 'test')?.data).toMatchObject({
      actionLabel: '查看条件',
      flowBlocked: false,
      hint: '暂不可发起'
    })
    expect(nodes.find(({ id }) => id === 'test-comparison')?.data.actionLabel).toBe('查看')
    expect(nodes.find(({ id }) => id === 'performance-optimization')?.data.hint).toBe('暂未接入')
    expect(getWorkflowStageData('optimize')?.title).toBe('优化闭环')
    expect(getWorkflowStageData('benchmark')).toBeNull()
  })

  it('keeps test readiness unknown when a legacy stage fact omits it', () => {
    const nodes = createWorkflowNodes(
      status(
        [
          { id: 'build', status: 'DONE' },
          { id: 'test', status: 'PENDING' }
        ],
        'test'
      )
    )
    expect(nodes.find(({ id }) => id === 'test')?.data).toMatchObject({
      actionLabel: '查看条件',
      hint: '执行条件待确认',
      recommended: false
    })
  })

  it('draws semantic edges independently of server failures and elevates only connected paths', () => {
    const current = status([{ id: 'x86-build', status: 'BLOCKED' }])
    const pending = { hasPendingBaseline: true, canConfirmBaseline: true }
    const edges = createWorkflowEdges(current, pending)
    const byId = (id: string) => edges.find((edge) => edge.id === id)
    expect(byId('assets-kb')?.style).toMatchObject({ stroke: '#5879B5' })
    expect(byId('manual-assets')?.style).toMatchObject({
      stroke: '#155bf3',
      strokeDasharray: '5 4'
    })
    expect(byId('x86-build-kb')?.style).toMatchObject({ stroke: '#27818d', strokeDasharray: '5 4' })
    expect(byId('assets-kb')?.markerEnd).toMatchObject({
      color: '#5879B5',
      width: 26,
      markerUnits: 'userSpaceOnUse'
    })
    expect(byId('x86-build-kb')?.markerEnd).toMatchObject({
      width: 24,
      markerUnits: 'userSpaceOnUse'
    })
    expect(byId('x86-build-rv-dependency-analysis')?.className).toContain('workflow-edge-blocked')
    expect(byId('x86-build-rv-dependency-analysis')?.style?.strokeDasharray).toBeUndefined()
    for (const id of ['memory-order-analysis', 'floating-point-analysis']) {
      expect(byId(`x86-build-${id}`)).toMatchObject({
        className: 'workflow-edge workflow-edge-evidence workflow-edge-waiting',
        style: { strokeDasharray: '5 4' }
      })
    }
    expect(byId('archive-input-archive')?.className).toContain('workflow-edge-evidence')
    expect(createWorkflowEdges(current, pending, edges)).toBe(edges)
    expect(inspectWorkflowEdges(edges).edges).toBe(edges)
    const { edges: highlighted } = inspectWorkflowEdges(edges, 'kb')
    for (const edge of highlighted) {
      const connected = edge.source === 'kb' || edge.target === 'kb'
      expect(edge.className?.includes('workflow-edge-inspected')).toBe(connected)
      if (!connected) expect(edge).toBe(byId(edge.id))
    }
  })

  it('shows the feedback action only for a pending baseline and removes it after confirmation', () => {
    const current = status([])
    const pending = { hasPendingBaseline: true, canConfirmBaseline: true }
    const feedback = (edges: ReturnType<typeof createWorkflowEdges>) =>
      edges.find((edge) => edge.id === 'manual-assets')
    expect(feedback(createWorkflowEdges(current))).toBeUndefined()
    const actionable = createWorkflowEdges(current, pending)
    expect(feedback(actionable)?.label).toBe('源码已更新，请重新确认分析基线')
    const locked = createWorkflowEdges(current, { ...pending, canConfirmBaseline: false }, actionable)
    expect(feedback(locked)?.label).toBe('源码已更新，请重新确认分析基线')
    const confirmed = createWorkflowEdges(current, { hasPendingBaseline: false, canConfirmBaseline: false }, locked)
    expect(feedback(confirmed)).toBeUndefined()
  })

  it('extends analysis inspection through the junction without activating sibling branches', () => {
    const edges = createWorkflowEdges()
    const { edges: inspected, adjacentNodeIds } = inspectWorkflowEdges(
      edges,
      'floating-point-analysis'
    )
    expect(adjacentNodeIds).toContain('report')
    expect(adjacentNodeIds).not.toContain('memory-order-analysis')
    expect(inspected.find(({ id }) => id === 'assessment-input-report')).toMatchObject({
      className: expect.stringContaining('workflow-edge-inspected'),
      data: { sweep: false }
    })
    expect(
      inspected.find(({ id }) => id === 'floating-point-analysis-assessment-input')?.data
    ).toMatchObject({ highlightAssessment: true, sweep: true, sourceHovered: false })
    expect(
      inspected.find(({ id }) => id === 'x86-build-floating-point-analysis')?.data
    ).toMatchObject({ highlightAssessment: false, sweep: false, targetHovered: false })
    expect(inspected.find(({ id }) => id === 'memory-order-analysis-assessment-input')).toBe(
      edges.find(({ id }) => id === 'memory-order-analysis-assessment-input')
    )
  })

  it('reveals all three analysis sources when inspecting the report', () => {
    const { edges, adjacentNodeIds } = inspectWorkflowEdges(createWorkflowEdges(), 'report')
    for (const id of [
      'rv-dependency-analysis',
      'memory-order-analysis',
      'floating-point-analysis'
    ]) {
      expect(adjacentNodeIds).toContain(id)
      expect(edges.find((edge) => edge.id === `${id}-assessment-input`)?.data?.sweep).toBe(true)
    }
    expect(adjacentNodeIds).not.toContain('x86-build')
  })

  it('preserves the same assessment relationships for keyboard inspection with motion disabled', () => {
    const edges = createWorkflowEdges()
    const keyboard = inspectWorkflowEdges(edges, 'memory-order-analysis', false)
    expect(keyboard.adjacentNodeIds).toEqual(
      inspectWorkflowEdges(edges, 'memory-order-analysis').adjacentNodeIds
    )
    const inspected = keyboard.edges.filter((edge) =>
      edge.className?.includes('workflow-edge-inspected')
    )
    expect(inspected).toHaveLength(4)
    expect(
      inspected.filter((edge) => edge.data?.highlightAssessment).map((edge) => edge.id)
    ).toEqual(['memory-order-analysis-assessment-input'])
    for (const edge of inspected) {
      expect(edge.data).toMatchObject({ sourceHovered: false, targetHovered: false, sweep: false })
    }
  })
})
