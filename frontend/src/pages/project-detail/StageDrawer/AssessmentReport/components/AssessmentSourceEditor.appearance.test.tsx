import { useEffect, useRef } from 'react'
import { act, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import AssessmentSourceEditor from './AssessmentSourceEditor'

const editor = vi.hoisted(() => ({
  createDecorationsCollection: vi.fn(),
  getModel: vi.fn(() => ({ getLineCount: () => 201, getValueInRange: () => '  😀a ' })),
  onDidChangeCursorSelection: vi.fn(),
  onMouseDown: vi.fn(),
  setPosition: vi.fn(),
  revealLineInCenter: vi.fn(),
  changeViewZones: vi.fn(),
  setScrollTop: vi.fn(),
  layout: vi.fn()
}))
vi.mock('@/components/MonacoEditor/configureMonaco', () => ({}))
vi.mock('@monaco-editor/react', () => ({
  default: function MockMonacoEditor({
    onMount,
    theme,
    options
  }: {
    onMount: (value: typeof editor) => void
    theme: string
    options: { glyphMargin: boolean; occurrencesHighlight: string }
  }) {
    const mounted = useRef(false)
    useEffect(() => {
      if (!mounted.current) {
        mounted.current = true
        onMount(editor)
      }
    }, [onMount])
    return (
      <div
        data-testid="monaco"
        data-theme={theme}
        data-occurrences={options.occurrencesHighlight}
        data-glyph-margin={String(options.glyphMargin)}
      />
    )
  }
}))
const props = {
  file: 'main.c',
  firstLine: 1001,
  highlightedLine: 1100,
  formOpen: false,
  value: 'int value;',
  issues: [{ id: 'i', line: 1100, titleZh: '问题', sourceZh: '依据', status: 'review' as const }],
  selectedIssueId: 'i',
  onOpenForm: vi.fn(),
  onIssueSelect: vi.fn(),
  onSelectionChange: vi.fn()
}
beforeEach(() => {
  vi.clearAllMocks()
  editor.createDecorationsCollection.mockReturnValue({ set: vi.fn() })
})
describe('assessment source native appearance', () => {
  it('keeps source layout and scroll unchanged while the manual dialog is open', async () => {
    const { rerender } = render(<AssessmentSourceEditor {...props} />)
    await waitFor(() => expect(editor.revealLineInCenter).toHaveBeenCalled())
    editor.layout.mockClear()
    editor.revealLineInCenter.mockClear()
    rerender(
      <AssessmentSourceEditor
        {...props}
        formOpen
        selection={{ code: 'int value;', line: 1, startColumn: 1, endLine: 1, endColumn: 11 }}
      />
    )
    expect(editor.changeViewZones).not.toHaveBeenCalled()
    expect(editor.setScrollTop).not.toHaveBeenCalled()
    expect(editor.revealLineInCenter).not.toHaveBeenCalled()
    expect(editor.layout).not.toHaveBeenCalled()
  })
  it('keeps every issue background visible without a selected issue or gutter glyph', async () => {
    render(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        showIssueBackgrounds
        selectedIssueId={undefined}
        highlightedLine={undefined}
        highlightedStatus={undefined}
        issues={[
          { ...props.issues[0], id: 'included', line: 1002, status: 'included' },
          props.issues[0],
          { ...props.issues[0], id: 'excluded', line: 1200, status: 'excluded' }
        ]}
      />
    )
    await screen.findByTestId('monaco')
    const decorations = editor.createDecorationsCollection.mock.calls[0][0]
    expect(decorations).toHaveLength(3)
    expect(
      decorations.map((value: { options: { className: string } }) => value.options.className)
    ).toEqual([
      'assessmentIssueLine assessmentIssueLine-included',
      'assessmentIssueLine assessmentIssueLine-review',
      'assessmentIssueLine assessmentIssueLine-excluded'
    ])
    expect(screen.getByTestId('monaco')).toHaveAttribute('data-glyph-margin', 'false')
  })

  it('preserves unselected backgrounds when switching the selected issue', async () => {
    const collection = { set: vi.fn() }
    editor.createDecorationsCollection.mockReturnValue(collection)
    const issues = [
      props.issues[0],
      { ...props.issues[0], id: 'other', line: 1002, status: 'included' as const }
    ]
    const view = render(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        showIssueBackgrounds
        showIssueGlyphs
        highlightedStatus="review"
        issues={issues}
      />
    )
    await screen.findByTestId('monaco')
    view.rerender(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        showIssueBackgrounds
        showIssueGlyphs
        issues={issues}
        selectedIssueId="other"
        highlightedLine={1002}
        highlightedStatus="included"
      />
    )
    await waitFor(() => expect(collection.set).toHaveBeenCalled())
    const decorations = collection.set.mock.lastCall![0]
    expect(
      decorations.filter((value: { options: { className?: string } }) =>
        value.options.className?.startsWith('assessmentIssueLine ')
      )
    ).toHaveLength(2)
    expect(
      decorations.filter(
        (value: { options: { glyphMarginClassName?: string } }) =>
          value.options.glyphMarginClassName
      )
    ).toHaveLength(2)
    expect(decorations).toContainEqual(
      expect.objectContaining({
        options: { isWholeLine: true, className: 'assessmentSelectedIssueLine-included', zIndex: 2 }
      })
    )
    expect(
      decorations.some(
        (value: { options: { className?: string } }) =>
          value.options.className === 'assessmentSelectedIssueLine-review'
      )
    ).toBe(false)
  })

  it('reports exact selected whitespace and UTF-16 columns without converting the local line twice', async () => {
    render(<AssessmentSourceEditor {...props} defaultAppearance />)
    await screen.findByTestId('monaco')
    const selection = { startLineNumber: 1, startColumn: 1, endLineNumber: 1, endColumn: 7 }
    act(() => editor.onDidChangeCursorSelection.mock.calls[0][0]({ selection }))
    expect(props.onSelectionChange).toHaveBeenLastCalledWith({
      code: '  😀a ',
      line: 1,
      startColumn: 1,
      endLine: 1,
      endColumn: 7
    })
  })
  it('restores explicit glyphs without making their decorations cover wrapped visual lines', async () => {
    render(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        showIssueGlyphs
        highlightedStatus="review"
      />
    )
    expect(await screen.findByTestId('monaco')).toHaveAttribute('data-glyph-margin', 'true')
    expect(editor.createDecorationsCollection).toHaveBeenCalledWith(
      expect.arrayContaining([
        expect.objectContaining({
          options: expect.objectContaining({
            isWholeLine: true,
            className: 'assessmentSelectedIssueLine-review',
            zIndex: 2
          })
        }),
        expect.objectContaining({
          options: expect.objectContaining({
            isWholeLine: false,
            glyphMarginClassName: expect.stringContaining('review')
          })
        })
      ])
    )
  })
  it.each(['review', 'included', 'excluded'] as const)(
    'adds an independent %s issue background without gutter glyphs',
    async (status) => {
      render(
        <AssessmentSourceEditor
          {...props}
          defaultAppearance
          theme="github-light"
          highlightedStatus={status}
        />
      )
      await screen.findByTestId('monaco')
      expect(editor.createDecorationsCollection).toHaveBeenCalledWith([
        expect.objectContaining({
          range: expect.objectContaining({ startLineNumber: 100 }),
          options: {
            isWholeLine: true,
            className: `assessmentSelectedIssueLine-${status}`,
            zIndex: 2
          }
        })
      ])
      expect(screen.getByTestId('monaco')).toHaveAttribute('data-glyph-margin', 'false')
    }
  )
  it('reveals again for another issue on the same line and repeated explicit navigation', async () => {
    const view = render(<AssessmentSourceEditor {...props} defaultAppearance />)
    await screen.findByTestId('monaco')
    const before = editor.revealLineInCenter.mock.calls.length
    view.rerender(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        selectedIssueId="same-line-other"
        revealRequest={1}
      />
    )
    await waitFor(() => expect(editor.revealLineInCenter).toHaveBeenCalledTimes(before + 1))
    view.rerender(
      <AssessmentSourceEditor
        {...props}
        defaultAppearance
        selectedIssueId="same-line-other"
        revealRequest={2}
      />
    )
    await waitFor(() => expect(editor.revealLineInCenter).toHaveBeenCalledTimes(before + 2))
    expect(editor.layout).toHaveBeenCalled()
    expect(editor.revealLineInCenter).toHaveBeenLastCalledWith(100)
  })
  it('uses the requested GitHub Light theme without restoring issue decorations', async () => {
    render(<AssessmentSourceEditor {...props} defaultAppearance theme="github-light" />)
    expect(await screen.findByTestId('monaco')).toHaveAttribute('data-theme', 'github-light')
    expect(screen.getByTestId('monaco')).toHaveAttribute('data-glyph-margin', 'false')
    expect(editor.createDecorationsCollection).toHaveBeenCalledWith([])
  })
  it('uses the built-in theme without custom glyphs or backgrounds and follows source locations', async () => {
    const view = render(<AssessmentSourceEditor {...props} defaultAppearance />)
    const monaco = await screen.findByTestId('monaco')
    expect(monaco).toHaveAttribute('data-theme', 'vs')
    expect(monaco).toHaveAttribute('data-occurrences', 'off')
    expect(monaco).toHaveAttribute('data-glyph-margin', 'false')
    expect(editor.createDecorationsCollection).toHaveBeenCalledWith([])
    expect(editor.setPosition).toHaveBeenCalledWith({ lineNumber: 100, column: 1 })
    view.rerender(<AssessmentSourceEditor {...props} defaultAppearance highlightedLine={1102} />)
    await waitFor(() =>
      expect(editor.setPosition).toHaveBeenCalledWith({ lineNumber: 102, column: 1 })
    )
    expect(editor.revealLineInCenter).toHaveBeenCalledWith(102)
  })
  it('keeps the existing preview appearance when native appearance is not requested', async () => {
    render(<AssessmentSourceEditor {...props} />)
    expect(await screen.findByTestId('monaco')).toHaveAttribute('data-theme', 'rvport-light')
    expect(screen.getByTestId('monaco')).toHaveAttribute('data-occurrences', 'singleFile')
    expect(screen.getByTestId('monaco')).toHaveAttribute('data-glyph-margin', 'true')
    expect(editor.createDecorationsCollection).toHaveBeenCalledWith(
      expect.arrayContaining([
        expect.objectContaining({
          options: expect.objectContaining({
            glyphMarginClassName: expect.stringContaining('active')
          })
        })
      ])
    )
    expect(editor.setPosition).not.toHaveBeenCalled()
  })
})
