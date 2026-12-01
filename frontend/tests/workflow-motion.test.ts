import { readFileSync } from 'node:fs'
import { compileString } from 'sass'
import { describe, expect, it } from 'vitest'

const stylesheet = compileString(
  readFileSync('src/pages/project-detail/Workflow/index.module.scss', 'utf8')
).css
const nodeStylesheet = compileString(
  readFileSync('src/pages/project-detail/Workflow/nodes/node.module.scss', 'utf8')
).css
const sweepStylesheet = compileString(
  readFileSync('src/pages/project-detail/Workflow/edges/WorkflowEdgeSignal.module.scss', 'utf8')
).css

describe('Workflow motion styles', () => {
  it('keeps edge width and dash semantics unchanged on hover', () => {
    expect(stylesheet).not.toMatch(/stroke-width|stroke-dasharray|animation\s*:/)
    expect(stylesheet).toMatch(/transition: opacity 160ms/)
  })

  it('runs the overlay continuously on hover and pauses when the pointer leaves', () => {
    expect(sweepStylesheet).toMatch(/prefers-reduced-motion: no-preference/)
    expect(sweepStylesheet).toMatch(/animation: edgeSweep 1.45s linear infinite paused/)
    expect(sweepStylesheet).toMatch(/animation-play-state: running/)
  })

  it('plays the analysis sweep once and delays the port pulse until the sweep ends', () => {
    expect(sweepStylesheet).toMatch(
      /animation: edgeSweep var\(--workflow-sweep-duration\) linear 1 both/
    )
    expect(sweepStylesheet).toMatch(
      /animation: portArrival 420ms ease-out var\(--workflow-sweep-duration\) both/
    )
  })

  it('keeps hovered analysis cards and other current and selected cards at their normal size', () => {
    expect(nodeStylesheet).toMatch(
      /\.stageNode:not\(\[data-assessment-source\]\):hover\s*\{[^{}]*transform:\s*scale\(1\.1\)/
    )
    expect(nodeStylesheet).not.toMatch(/\[data-current-stage=['"]true['"]\][^{}]*transform/)
    expect(nodeStylesheet).not.toMatch(/\[data-selected=['"]true['"]\][^{}]*transform/)
  })
})
