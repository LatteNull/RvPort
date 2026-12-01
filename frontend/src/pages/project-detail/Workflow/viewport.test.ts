import { describe, expect, it } from 'vitest'

import { canvasStagePositions, WORKFLOW_STAGE_HEIGHT, WORKFLOW_STAGE_WIDTH } from './canvasLayout'
import { getWorkflowInitialViewport } from './viewport'

describe('Workflow initial viewport', () => {
  it.each([1229, 1380, 1840])(
    'shows the five main stages when the entry viewport is %ipx wide',
    (width) => {
      const { x, zoom } = getWorkflowInitialViewport(width, 720)
      expect(x + canvasStagePositions.project.x * zoom).toBeGreaterThan(0)
      expect(x + (canvasStagePositions.manual.x + WORKFLOW_STAGE_WIDTH) * zoom).toBeLessThan(width)
      expect(zoom).toBeGreaterThanOrEqual(0.625)
    }
  )

  it('keeps the late recommended stage readable on a narrow canvas', () => {
    const stage = canvasStagePositions.manual
    const { x, zoom } = getWorkflowInitialViewport(972, 410, {
      x: stage.x + WORKFLOW_STAGE_WIDTH / 2,
      y: stage.y + WORKFLOW_STAGE_HEIGHT / 2
    })
    expect(zoom).toBeGreaterThanOrEqual(0.625)
    expect(x + stage.x * zoom).toBeGreaterThan(0)
    expect(x + (stage.x + WORKFLOW_STAGE_WIDTH) * zoom).toBeLessThan(972)
  })

  it('brings a direct drawer target into both axes at a short viewport height', () => {
    const stage = canvasStagePositions.test
    const { y, zoom } = getWorkflowInitialViewport(972, 320, {
      x: stage.x + WORKFLOW_STAGE_WIDTH / 2,
      y: stage.y + WORKFLOW_STAGE_HEIGHT / 2
    })
    expect(y + stage.y * zoom).toBeGreaterThan(0)
    expect(y + (stage.y + WORKFLOW_STAGE_HEIGHT) * zoom).toBeLessThan(320)
  })
})
