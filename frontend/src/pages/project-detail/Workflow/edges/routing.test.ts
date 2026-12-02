import { Position } from '@xyflow/react'
import { describe, expect, it } from 'vitest'

import {
  getAssessmentSweepPath,
  getEmphasizedEndpoint,
  getFeedbackRoute,
  getWorkflowEdgeLabel,
  getWorkflowEdgePath,
  getWorkflowStepPath
} from './routing'

describe('workflow edge routing', () => {
  it('routes the repair result straight down even with a subpixel port offset', () => {
    expect(
      getWorkflowEdgePath('manual-verification', {
        sourceX: 1844.25,
        sourceY: 266,
        targetX: 1843.75,
        targetY: 394
      })
    ).toBe('M 1844.25 266 V 394')
  })

  it('routes the enhancement around the main track to the underside of the scan card', () => {
    expect(
      getWorkflowEdgePath('x86-build-kb', {
        sourceX: 438,
        sourceY: 479,
        targetX: 724,
        targetY: 266
      })
    ).toBe('M 438 479 V 330 H 724 V 266')
    expect(getWorkflowEdgeLabel('x86-build-kb', 438, 479, 724, 266)).toEqual({
      x: 581,
      y: 319,
      anchor: 'middle'
    })
  })

  it('separates the required analysis line from optional enhancement and keeps the report input', () => {
    expect(
      getWorkflowEdgePath('x86-build-rv-dependency-analysis', {
        sourceX: 546,
        sourceY: 526,
        targetX: 724,
        targetY: 479
      })
    ).toBe('M 546 526 H 579 V 458 H 724 V 479')
    expect(
      getWorkflowEdgePath('x86-build-floating-point-analysis', {
        sourceX: 546,
        sourceY: 509,
        targetX: 1184,
        targetY: 479
      })
    ).toBe('M 546 509 H 566 V 449 H 1184 V 479')
    expect(getWorkflowEdgeLabel('x86-build-floating-point-analysis', 546, 509, 1184, 479)).toEqual({
      x: 1069,
      y: 433,
      anchor: 'middle'
    })
    expect(
      getWorkflowEdgePath('assessment-input-report', {
        sourceX: 1308,
        sourceY: 601,
        targetX: 1184,
        targetY: 266
      })
    ).toBe('M 724 601 H 1308 V 333 H 1184 V 266')
  })

  it('matches endpoint movement to the hover scale and keeps the original point at rest', () => {
    expect(getEmphasizedEndpoint(100, 50, Position.Left, 1)).toEqual({ x: 89.2, y: 50 })
    expect(getEmphasizedEndpoint(100, 50, Position.Right, 1)).toEqual({ x: 110.8, y: 50 })
    expect(getEmphasizedEndpoint(100, 50, Position.Top, 1)).toEqual({ x: 100, y: 45.3 })
    expect(getEmphasizedEndpoint(100, 50, Position.Bottom, 1)).toEqual({ x: 100, y: 54.7 })
    expect(getEmphasizedEndpoint(100, 50, Position.Left, 0)).toEqual({ x: 100, y: 50 })
  })

  it('draws the shared evidence line once, with the other paths joining vertically', () => {
    const points = { sourceX: 724, sourceY: 573, targetX: 1308, targetY: 601 }
    expect(getWorkflowEdgePath('rv-dependency-analysis-assessment-input', points)).toBe(
      'M 724 573 V 601'
    )
    expect(
      getWorkflowEdgePath('memory-order-analysis-assessment-input', { ...points, sourceX: 954 })
    ).toBe('M 954 573 V 601')
  })

  it.each([724, 954, 1184])('stitches the branch at x=%i to the report in a single path', (x) => {
    expect(getAssessmentSweepPath(x, 573)).toBe(`M ${x} 573 V 601 H 1308 V 333 H 1184 V 266`)
  })

  it.each([0.000001, 0.5, 1])(
    'centers the repair label above both cards with a %spx measured endpoint offset',
    (delta) => {
      const sourceX = 1844 + delta
      const targetX = 724 + delta
      const manual = getFeedbackRoute(sourceX, 172, targetX, 173)
      expect(manual.labelX).toBeCloseTo((sourceX + targetX) / 2)
      expect(manual.laneY).toBe(110)
      expect(manual.path).toContain(`V 110 H ${targetX} V 173`)
    }
  )

  it.each([36, 38, 40])('keeps a single vertical channel across a %ipx gap', (gap) => {
    const path = getWorkflowStepPath({
      sourceX: 0,
      sourceY: 0,
      sourcePosition: Position.Right,
      targetX: gap,
      targetY: 130,
      targetPosition: Position.Left
    })
    expect(path.match(/Q/g)).toHaveLength(2)
    expect(path).toContain(`L${gap / 2} 65`)
  })
})
