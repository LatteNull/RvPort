import { createContext } from 'react'

import { WORKFLOW_DRAWER_WIDTHS } from '@/theme'

import type { WorkflowStageId } from '../Workflow/topology'

type DrawerTier = keyof typeof WORKFLOW_DRAWER_WIDTHS

const drawerTiers: ReadonlyMap<string, DrawerTier> = new Map(
  Object.entries({
    project: 'compact',
    env: 'wide',
    assets: 'wide',
    'x86-build': 'standard',
    'rv-dependency-analysis': 'wide',
    kb: 'wide',
    'memory-order-analysis': 'wide',
    'floating-point-analysis': 'wide',
    report: 'wide',
    manual: 'wide',
    build: 'standard',
    test: 'standard',
    'test-comparison': 'compact',
    'performance-optimization': 'compact',
    optimize: 'standard',
    archive: 'standard'
  } satisfies Record<WorkflowStageId, DrawerTier>)
)

export function getStageDrawerWidth(stageId?: string) {
  const tier = stageId ? drawerTiers.get(stageId) : undefined
  return WORKFLOW_DRAWER_WIDTHS[tier ?? 'standard']
}

export const StageDrawerWidthContext = createContext(getStageDrawerWidth())
