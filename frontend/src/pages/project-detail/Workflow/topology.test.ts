import { describe, expect, it } from 'vitest'

import { canvasGroups, canvasJunctions, canvasStagePositions, workflowEdges } from './canvasLayout'
import { createWorkflowNodes } from './nodes'
import { navigationGroups, WORKFLOW_STAGE_IDS, workflowStages } from './topology'

describe('图 1 拓扑', () => {
  it('shows all 15 canvas cards with distinct positions and keeps the legacy optimization route', () => {
    const ids = createWorkflowNodes()
      .filter((node) => node.type === 'pipeline-stage')
      .map(({ id }) => id)
    expect(ids).toEqual(expect.arrayContaining(Object.keys(canvasStagePositions)))
    expect(ids).toHaveLength(15)
    expect(new Set(Object.values(canvasStagePositions).map(({ x, y }) => `${x},${y}`)).size).toBe(
      15
    )
    expect(ids).not.toContain('optimize')
    expect(WORKFLOW_STAGE_IDS).toContain('optimize')
    expect(navigationGroups.some(({ stageIds }) => stageIds.includes('optimize'))).toBe(true)
  })

  it('shows five left-to-right recommended stages with a return path from repair to source management', () => {
    const recommended = workflowEdges.filter(({ relation }) => relation === 'recommended')
    expect(recommended.map(({ source, target }) => [source, target])).toEqual([
      ['project', 'assets'],
      ['assets', 'kb'],
      ['kb', 'report'],
      ['report', 'manual']
    ])
    expect(workflowEdges.filter(({ relation }) => relation === 'feedback')).toEqual([
      expect.objectContaining({
        source: 'manual',
        target: 'assets',
        targetHandle: 'top',
        label: '源码已更新，请重新确认分析基线'
      })
    ])
    expect(canvasStagePositions.project.y).toBe(canvasStagePositions.manual.y)
  })

  it('distinguishes x86 prerequisites, scan enhancement and optional report inputs', () => {
    const supplementary = [
      'rv-dependency-analysis',
      'memory-order-analysis',
      'floating-point-analysis'
    ]
    expect(
      workflowEdges
        .filter(({ source, relation }) => source === 'x86-build' && relation === 'required')
        .map(({ target }) => target)
    ).toEqual(['rv-dependency-analysis'])
    expect(
      workflowEdges
        .filter(({ source, relation }) => source === 'x86-build' && relation === 'evidence')
        .map(({ target }) => target)
    ).toEqual(['memory-order-analysis', 'floating-point-analysis', 'kb'])
    expect(workflowEdges).toContainEqual(
      expect.objectContaining({
        source: 'x86-build',
        target: 'kb',
        relation: 'evidence'
      })
    )
    expect(
      workflowEdges
        .filter(({ target }) => target === 'assessment-input')
        .map(({ source }) => source)
    ).toEqual(supplementary)
    for (const target of ['memory-order-analysis', 'floating-point-analysis']) {
      expect(workflowStages.find((stage) => stage.id === target)?.prerequisiteIds).toEqual([
        'assets'
      ])
      expect(
        workflowEdges
          .filter((edge) => edge.target === target && edge.relation === 'required')
          .map((edge) => edge.source)
      ).toEqual(['assets'])
    }
    expect(workflowStages.find(({ id }) => id === 'report')?.prerequisiteIds).toEqual([])
  })

  it('keeps validation siblings grouped and archive on a separate result edge', () => {
    const siblings = [
      canvasStagePositions.build,
      canvasStagePositions.test,
      canvasStagePositions['test-comparison'],
      canvasStagePositions['performance-optimization']
    ]
    const group = canvasGroups.find(({ id }) => id === 'optimization-test')!
    expect(new Set(siblings.map(({ y }) => y)).size).toBe(1)
    expect(siblings.every(({ x }) => x > group.x && x < group.x + group.width)).toBe(true)
    expect(canvasStagePositions.archive.x).toBeGreaterThan(group.x + group.width)
    expect(
      workflowEdges.filter(({ source }) => source === 'env').map(({ target }) => target)
    ).toEqual(['x86-build'])
    expect(workflowEdges.filter(({ target }) => target === 'archive')).toEqual([
      expect.objectContaining({ source: 'archive-input', relation: 'evidence' })
    ])
  })

  it('resolves all endpoints and keeps actual prerequisite evaluation acyclic', () => {
    const endpoints = new Set([
      ...Object.keys(canvasStagePositions),
      ...canvasGroups.map(({ id }) => `group-${id}`),
      ...canvasJunctions.map(({ id }) => id)
    ])
    for (const { source, target } of workflowEdges) {
      expect(endpoints.has(source) && endpoints.has(target), `${source} → ${target}`).toBe(true)
    }
    const positions = new Map<string, number>(workflowStages.map(({ id }, index) => [id, index]))
    for (const [index, stage] of workflowStages.entries()) {
      for (const prerequisite of stage.prerequisiteIds) {
        expect(positions.get(prerequisite), stage.id).toBeLessThan(index)
      }
    }
  })
})
