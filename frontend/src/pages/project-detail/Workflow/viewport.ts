import type { Viewport, XYPosition } from '@xyflow/react'

import {
  canvasGroups,
  recommendedGroup,
  WORKFLOW_STAGE_HEIGHT,
  WORKFLOW_STAGE_WIDTH
} from './canvasLayout'

const padding = 24
const minReadableZoom = 0.625
const maxInitialZoom = 0.9
const layoutTop = recommendedGroup.y - 56
const layoutBottom = Math.max(...canvasGroups.map(({ y, height }) => y + height))
const layoutHeight = layoutBottom - layoutTop

export function workflowFocusDuration() {
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 280
}

export function getWorkflowInitialViewport(
  width: number,
  height: number,
  focus?: XYPosition | null
): Viewport {
  const zoom = Math.max(
    minReadableZoom,
    Math.min(
      maxInitialZoom,
      (width - padding * 2) / recommendedGroup.width,
      (height - padding * 2) / layoutHeight
    )
  )
  const x = padding - recommendedGroup.x * zoom
  const y = Math.max(padding, (height - layoutHeight * zoom) / 2) - layoutTop * zoom
  if (!focus) return { x, y, zoom }

  // 窄屏保留可读字号，只平移到足以完整显示当前卡片的位置。
  return {
    x: keepVisible(x, width, focus.x, WORKFLOW_STAGE_WIDTH, zoom),
    y: keepVisible(y, height, focus.y, WORKFLOW_STAGE_HEIGHT, zoom),
    zoom
  }
}

function keepVisible(offset: number, size: number, center: number, length: number, zoom: number) {
  const start = (center - length / 2) * zoom
  const end = (center + length / 2) * zoom
  return Math.min(Math.max(offset, padding - start), size - padding - end)
}
