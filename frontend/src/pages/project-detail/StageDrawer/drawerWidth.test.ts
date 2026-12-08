import { describe, expect, it } from 'vitest'

import { WORKFLOW_DRAWER_WIDTHS } from '@/theme'

import { WORKFLOW_STAGE_IDS } from '../Workflow/topology'
import { getStageDrawerWidth } from './drawerWidth'

describe('project stage drawer width', () => {
  it('assigns every workflow stage a viewport-bounded width', () => {
    expect(
      Object.fromEntries(WORKFLOW_STAGE_IDS.map((id) => [id, getStageDrawerWidth(id)]))
    ).toEqual({
      project: 'min(100vw, 1040px)',
      env: 'min(100vw, 1040px)',
      assets: 'min(100vw, 1440px)',
      'x86-build': 'min(100vw, 1040px)',
      'rv-dependency-analysis': 'min(100vw, 1040px)',
      kb: 'min(100vw, 1040px)',
      'memory-order-analysis': 'min(100vw, 1040px)',
      'floating-point-analysis': 'min(100vw, 1040px)',
      report: 'min(100vw, 1040px)',
      manual: 'min(100vw, 1440px)',
      build: 'min(100vw, 1040px)',
      test: 'min(100vw, 1040px)',
      'test-comparison': 'min(100vw, 1040px)',
      'performance-optimization': 'min(100vw, 1040px)',
      optimize: 'min(100vw, 1040px)',
      archive: 'min(100vw, 1040px)'
    })
  })

  it.each([undefined, 'unknown-stage', '__proto__'])(
    'uses the standard width for %s',
    (stageId) => {
      expect(getStageDrawerWidth(stageId)).toBe('min(100vw, 1040px)')
    }
  )

  it('caps both tiers at the viewport', () => {
    expect(WORKFLOW_DRAWER_WIDTHS).toEqual({
      standard: 'min(100vw, 1040px)',
      wide: 'min(100vw, 1440px)'
    })
  })
})
