import { describe, expect, it } from 'vitest'

import { WORKFLOW_STAGE_IDS } from '../Workflow/topology'
import { getStageDrawerWidth } from './drawerWidth'

describe('project stage drawer width', () => {
  it('assigns every workflow stage a viewport-bounded width', () => {
    expect(Object.fromEntries(WORKFLOW_STAGE_IDS.map((id) => [id, getStageDrawerWidth(id)]))).toEqual({
      project: 'min(100vw, 800px)',
      env: 'min(100vw, 1440px)',
      assets: 'min(100vw, 1440px)',
      'x86-build': 'min(100vw, 1040px)',
      'rv-dependency-analysis': 'min(100vw, 1440px)',
      kb: 'min(100vw, 1440px)',
      'memory-order-analysis': 'min(100vw, 1440px)',
      'floating-point-analysis': 'min(100vw, 1440px)',
      report: 'min(100vw, 1440px)',
      manual: 'min(100vw, 1440px)',
      build: 'min(100vw, 1040px)',
      test: 'min(100vw, 1040px)',
      'test-comparison': 'min(100vw, 800px)',
      'performance-optimization': 'min(100vw, 800px)',
      optimize: 'min(100vw, 1040px)',
      archive: 'min(100vw, 1040px)'
    })
  })

  it.each([undefined, 'unknown-stage', '__proto__'])('uses the standard width for %s', (stageId) => {
    expect(getStageDrawerWidth(stageId)).toBe('min(100vw, 1040px)')
  })
})
