import { describe, expect, it } from 'vitest'

import type { ProjectWorkflowStatus } from '@/types/project'

import { deriveWorkflowPresentation } from './presentation'
import { workflowStages } from './topology'

function status(
  overrides: Record<string, ProjectWorkflowStatus['stages'][number]['status']>
): ProjectWorkflowStatus {
  return {
    activeEdgeIds: [],
    currentStageId: '',
    projectId: 'project-1',
    stages: workflowStages.map((stage) => ({
      id: stage.id,
      status: overrides[stage.id] ?? 'PENDING'
    })),
    updatedAt: '2026-09-10T00:00:00Z'
  }
}

describe('workflow presentation state', () => {
  it.each(['PENDING', 'BLOCKED'] as const)(
    'keeps source management and knowledge-base scanning independent when environment is %s',
    (environmentStatus) => {
      const presentation = deriveWorkflowPresentation(
        status({ project: 'DONE', env: environmentStatus, assets: 'DONE', 'x86-build': 'BLOCKED' })
      )
      expect(presentation.get('assets')).toMatchObject({ status: 'done', flowBlocked: false })
      expect(presentation.get('kb')).toMatchObject({ assistStatus: 'READY', flowBlocked: false })
      expect(presentation.get('memory-order-analysis')).toMatchObject({
        assistStatus: 'READY',
        flowBlocked: false
      })
      expect(presentation.get('floating-point-analysis')).toMatchObject({
        assistStatus: 'READY',
        flowBlocked: false
      })
      expect(presentation.get('rv-dependency-analysis')).toMatchObject({ assistStatus: 'BLOCKED' })
    }
  )
  it('marks a pending stage ready after every prerequisite is done', () => {
    const presentation = deriveWorkflowPresentation(
      status({ assets: 'DONE', env: 'DONE', project: 'DONE' })
    )

    expect(presentation.get('kb')).toMatchObject({ assistStatus: 'READY', dependencyIds: [] })
    expect(presentation.get('x86-build')).toMatchObject({ assistStatus: 'READY' })
  })

  it('does not turn an unfinished analysis into a report gate', () => {
    const presentation = deriveWorkflowPresentation(
      status({ assets: 'DONE', kb: 'DONE', project: 'DONE', 'rv-dependency-analysis': 'RUNNING' })
    )

    expect(presentation.get('report')).toMatchObject({ assistStatus: null, flowBlocked: false })
  })

  it('propagates an upstream block through pending descendants', () => {
    const presentation = deriveWorkflowPresentation(
      status({ assets: 'DONE', env: 'DONE', kb: 'DONE', project: 'DONE', 'x86-build': 'BLOCKED' })
    )

    expect(presentation.get('rv-dependency-analysis')).toMatchObject({
      assistStatus: 'BLOCKED',
      dependencyIds: ['x86-build']
    })
    expect(presentation.get('report')).toMatchObject({ assistStatus: null, flowBlocked: false })
    expect(presentation.get('archive')).not.toMatchObject({ assistStatus: 'BLOCKED' })
  })

  it('stops propagated blocking at a completed stage boundary', () => {
    const presentation = deriveWorkflowPresentation(
      status({ kb: 'BLOCKED', report: 'DONE', 'rv-dependency-analysis': 'DONE' })
    )

    expect(presentation.get('report')).toMatchObject({
      assistStatus: null,
      blockedByIds: [],
      flowBlocked: false,
      status: 'done'
    })
    expect(presentation.get('build')).toMatchObject({
      assistStatus: 'WAITING',
      dependencyIds: ['env'],
      blockedByIds: [],
      flowBlocked: false
    })
  })

  it('derives build assistance from environment management rather than repair', () => {
    const presentation = deriveWorkflowPresentation(
      status({ project: 'DONE', env: 'DONE', manual: 'BLOCKED' })
    )

    expect(presentation.get('build')).toMatchObject({
      assistStatus: 'READY',
      dependencyIds: [],
      flowBlocked: false
    })
  })

  it('does not add an assist state after a stage enters its own lifecycle', () => {
    const presentation = deriveWorkflowPresentation(status({ project: 'DONE', report: 'RUNNING' }))

    expect(presentation.get('report')).toMatchObject({ assistStatus: null, status: 'running' })
  })

  it('does not treat feedback edges as required prerequisites', () => {
    const presentation = deriveWorkflowPresentation(
      status({ manual: 'BLOCKED', project: 'DONE', env: 'PENDING' })
    )

    expect(presentation.get('assets')).toMatchObject({ assistStatus: 'READY' })
    expect(presentation.get('build')).toMatchObject({
      assistStatus: 'WAITING',
      dependencyIds: ['env']
    })
  })
})

describe('specialized analysis facts and report evidence', () => {
  it('keeps independent analyses ready when x86 build is blocked', () => {
    const workflowStatus = {
      projectId: 'p',
      currentStageId: 'x86-build',
      activeEdgeIds: [],
      updatedAt: '',
      stages: [
        { id: 'project', status: 'DONE' },
        { id: 'assets', status: 'DONE' },
        { id: 'x86-build', status: 'BLOCKED' },
        { id: 'kb', status: 'PENDING' },
        { id: 'rv-dependency-analysis', status: 'PENDING' }
      ]
    } as ProjectWorkflowStatus
    const presentation = deriveWorkflowPresentation(workflowStatus)
    expect(presentation.get('memory-order-analysis')).toMatchObject({
      status: 'pending',
      assistStatus: 'READY',
      flowBlocked: false
    })
    expect(presentation.get('floating-point-analysis')).toMatchObject({
      status: 'pending',
      assistStatus: 'READY',
      flowBlocked: false
    })
    expect(presentation.get('report')).toMatchObject({ flowBlocked: false })
  })
  it('uses the official backend stage fact', () => {
    const workflowStatus = {
      projectId: 'p',
      currentStageId: 'memory-order-analysis',
      activeEdgeIds: [],
      updatedAt: '',
      stages: [{ id: 'memory-order-analysis', status: 'RUNNING' }]
    } as ProjectWorkflowStatus
    expect(deriveWorkflowPresentation(workflowStatus).get('memory-order-analysis')).toMatchObject({
      status: 'running'
    })
  })
})
