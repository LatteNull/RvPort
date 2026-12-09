import { compile } from 'sass'
import { describe, expect, it } from 'vitest'

const stageDrawer = 'src/pages/project-detail/StageDrawer'

describe('Drawer column layouts', () => {
  it('aligns both Git import rows and stacks the fields below 640px of form width', () => {
    const { css } = compile(`${stageDrawer}/Assets/index.module.scss`)

    expect(css).toMatch(/\.gitForm\s*\{[^}]*grid-template-columns: repeat\(2, minmax\(0, 1fr\)\);/)
    expect(css).toMatch(
      /@container \(width < 640px\)\s*\{\s*\.gitForm > :global\(\.ant-form-item\)\s*\{\s*grid-column: 1\s*\/\s*-1;/
    )
    expect(css).not.toMatch(/\.gitForm [^{]*(?:first-child|nth-child)/)
  })

  it('allocates the assessment panes by proportion and reflows using the content width', () => {
    const { css } = compile(
      `${stageDrawer}/AssessmentReport/components/AssessmentReviewBrowser.module.scss`
    )

    expect(css).toMatch(/container:\s*assessment-review\s*\/\s*inline-size;/)
    expect(css).toContain(
      'grid-template-columns: clamp(200px, 16%, 280px) minmax(0, 3fr) minmax(260px, 2fr);'
    )
    expect(css).toContain('@container assessment-review (max-width: 1040px)')
    expect(css).toContain('grid-template-columns: clamp(160px, 22%, 240px) minmax(0, 1fr);')
    expect(css).toMatch(/\.columns\[data-active-pane=["']?source["']?\] > :last-child/)
    expect(css).toMatch(/\.columns\[data-active-pane=["']?evidence["']?\] > :not\(:last-child\)/)
    expect(css).toMatch(
      /@container assessment-review \(max-width: 732px\)\s*\{\s*\.columns\s*\{\s*grid-template-columns: minmax\(0, 1fr\);/
    )
  })

  it.each(['Build', 'X86Build', 'AutomatedTest', 'components/StageViewLoading'])(
    'gives the editor and options a shared 70:30 split in %s',
    (stage) => {
      const { css } = compile(`${stageDrawer}/${stage}/index.module.scss`)

      expect(css).toContain('grid-template-columns: minmax(0, 7fr) minmax(min(36%, 260px), 3fr);')
    }
  )

  it.each([
    ['DependencyAnalysis', 'clamp(132px, 16%, 240px) minmax(0, 1fr)'],
    ['Environment', 'minmax(0, 3fr) minmax(0, 2fr)']
  ])('keeps %s content columns proportional', (stage, columns) => {
    const { css } = compile(`${stageDrawer}/${stage}/index.module.scss`)

    expect(css).toContain(`grid-template-columns: ${columns};`)
  })

  it('balances evidence and source in finding details and stacks both in a narrow container', () => {
    const { css } = compile(`${stageDrawer}/components/FindingDetail/index.module.scss`)

    expect(css).toContain('grid-template-columns: minmax(290px, 7fr) minmax(0, 13fr);')
    expect(css).toMatch(
      /@container finding-detail \(max-width: 970px\)\s*\{\s*\.evidenceWorkbench\s*\{[^}]*grid-template-columns:\s*minmax\(0, 1fr\);/
    )
  })

  it('lets the embedded overview grow with its timeline and scroll with the drawer', () => {
    const { css } = compile('src/pages/project-detail/MigrationRun/index.module.scss')
    expect(css).toMatch(/\[data-inline-review\] \.workspace:not\(\[data-review\]\)\s*\{[^}]*flex: none;/)
    expect(css).toMatch(/\[data-inline-review\] \.workspace:not\(\[data-review\]\) \.activity\s*\{[^}]*overflow: visible;/)
  })

  it('truncates action summaries to the available width on one line', () => {
    const { css } = compile('src/pages/project-detail/MigrationRun/components/MigrationTurns.module.scss')
    const rule = css.match(/\.summary\s*\{([^}]+)\}/)?.[1]
    expect(rule).toContain('white-space: nowrap;')
    expect(rule).toContain('overflow: hidden;')
    expect(rule).toContain('text-overflow: ellipsis;')
  })

  it('keeps the tree beside the review until the workspace needs a single column', () => {
    const { css } = compile('src/pages/project-detail/MigrationRun/index.module.scss')

    expect(css).toMatch(
      /\[data-inline-review\] \.workspace\[data-review\]\s*\{[^}]*height: calc\(100dvh - 88px\);/
    )
    expect(css).toContain(
      'grid-template-columns: minmax(168px, 22fr) minmax(0, 59.5fr) minmax(184px, 18.5fr);'
    )
    expect(css).toContain('grid-template-columns: minmax(0, 1fr) clamp(180px, 22%, 250px);')
    expect(css).toMatch(
      /\[data-layout=["']?single["']?\]\s*\{\s*grid-template-columns: minmax\(0, 1fr\);/
    )
    expect(css).toMatch(
      /\.workspace\[data-layout=["']?single["']?\] \.files\s*\{\s*position: absolute;/
    )
  })
})
