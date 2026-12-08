import { createContext } from 'react'

import { WORKFLOW_DRAWER_WIDTHS } from '@/theme'

import type { WorkflowStageId } from '../Workflow/topology'

const wideStages = new Set<string>(['assets', 'manual'] satisfies WorkflowStageId[])

export function getStageDrawerWidth(stageId?: string) {
  return stageId && wideStages.has(stageId)
    ? WORKFLOW_DRAWER_WIDTHS.wide
    : WORKFLOW_DRAWER_WIDTHS.standard
}

export const StageDrawerWidthContext = createContext(getStageDrawerWidth())
