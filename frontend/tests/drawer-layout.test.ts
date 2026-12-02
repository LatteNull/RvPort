import { compile } from 'sass'
import { describe, expect, it } from 'vitest'

const stageDrawer = 'src/pages/project-detail/StageDrawer'

describe('Drawer column layouts', () => {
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

  it('allocates migration review columns by proportion as the file picker folds away', () => {
    const { css } = compile('src/pages/project-detail/MigrationRun/index.module.scss')

    expect(css).toContain(
      'grid-template-columns: minmax(168px, 17.5fr) minmax(0, 64fr) minmax(184px, 18.5fr);'
    )
    expect(css).toMatch(
      /@media \(width < 1200px\)\s*\{\s*\.root \.workspace\s*\{\s*grid-template-columns: minmax\(160px, 21fr\) minmax\(0, 79fr\);/
    )
    expect(css).toMatch(
      /@media \(width < 720px\)\s*\{\s*\.root \.workspace\s*\{\s*grid-template-columns: minmax\(0, 1fr\);/
    )
  })
})
