import { lazy, Suspense, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { OnMount } from '@monaco-editor/react'
import type { editor as MonacoEditorApi } from 'monaco-editor'

import { sourceLanguage } from '@/utils/sourceLanguage'

import {
  buildIssueBackgroundDecorations,
  buildIssueDecorations,
  buildIssueGlyphDecorations,
  buildSelectedIssueDecoration,
  type SourceIssue
} from './assessmentSourceDecorations'

import styles from './AssessmentWorkspace.module.scss'

const Editor = lazy(async () => {
  await import('@/components/MonacoEditor/configureMonaco')
  const { default: MonacoEditor } = await import('@monaco-editor/react')
  return { default: MonacoEditor }
})

export interface SourceSelection {
  code: string
  line: number
  startColumn: number
  endLine?: number
  endColumn?: number
}

interface AssessmentSourceEditorProps {
  defaultAppearance?: boolean
  showIssueGlyphs?: boolean
  showIssueBackgrounds?: boolean
  theme?: string
  file: string
  sourcePath?: string
  firstLine?: number
  formOpen: boolean
  highlightedLine?: number
  highlightedStatus?: SourceIssue['status']
  revealRequest?: number
  revealLine?: number
  onViewportChange?: (first: number, last: number, direction?: 'before' | 'after') => void
  issues: SourceIssue[]
  onOpenForm: () => void
  onIssueSelect: (id: string, line?: number) => void
  onSelectionChange: (selection?: SourceSelection) => void
  selection?: SourceSelection
  selectedIssueId?: string
  showSelectionAction?: boolean
  value: string
}

export default function AssessmentSourceEditor({
  defaultAppearance = false,
  showIssueGlyphs = false,
  showIssueBackgrounds = false,
  theme,
  file,
  sourcePath,
  firstLine = 1,
  formOpen,
  highlightedLine,
  highlightedStatus,
  revealRequest = 0,
  revealLine = highlightedLine,
  onViewportChange,
  issues,
  onOpenForm,
  onIssueSelect,
  onSelectionChange,
  selection,
  selectedIssueId,
  showSelectionAction = true,
  value
}: AssessmentSourceEditorProps) {
  const editorRef = useRef<Parameters<OnMount>[0] | null>(null)
  const [editorReady, setEditorReady] = useState(false)
  const [actionTop, setActionTop] = useState<number | null>(null)
  const decorationsRef = useRef<MonacoEditorApi.IEditorDecorationsCollection | null>(null)
  const issuesRef = useRef(issues)
  const issueSelectCallback = useRef(onIssueSelect)
  const selectionCallback = useRef(onSelectionChange)

  const modelSource = useRef({ firstLine, value })
  const replacingModel = useRef(false)
  const viewportCallback = useRef(onViewportChange)
  const viewport = (
    editor: MonacoEditorApi.IStandaloneCodeEditor,
    direction?: 'before' | 'after'
  ) => {
    if (replacingModel.current || !viewportCallback.current) return
    const ranges = editor.getVisibleRanges()
    const first = ranges[0]
    const last = ranges.at(-1)
    const offset = modelSource.current.firstLine - 1
    if (first && last)
      viewportCallback.current(
        first.startLineNumber + offset,
        last.endLineNumber + offset,
        direction
      )
  }

  useLayoutEffect(() => {
    viewportCallback.current = onViewportChange
    const editor = editorRef.current
    const previous = modelSource.current
    if (!editor || (previous.firstLine === firstLine && previous.value === value)) return
    const model = editor.getModel()
    if (!model) return
    const shift = previous.firstLine - firstLine
    const firstVisible = editor.getVisibleRanges()[0]?.startLineNumber ?? 1
    const offset = editor.getScrollTop() - editor.getTopForLineNumber(firstVisible)
    const horizontal = editor.getScrollLeft()
    const selections = editor.getSelections()
    const canPreserve = shift >= 0 && firstVisible + shift <= value.split('\n').length
    replacingModel.current = true
    modelSource.current = { firstLine, value }
    model.setValue(value)
    if (canPreserve) {
      if (selections?.length)
        editor.setSelections(
          selections.map((selection) => ({
            selectionStartLineNumber: selection.selectionStartLineNumber + shift,
            selectionStartColumn: selection.selectionStartColumn,
            positionLineNumber: selection.positionLineNumber + shift,
            positionColumn: selection.positionColumn
          }))
        )
      editor.setScrollPosition({
        scrollTop: editor.getTopForLineNumber(firstVisible + shift) + offset,
        scrollLeft: horizontal
      })
    }
    replacingModel.current = false
  }, [firstLine, onViewportChange, value])

  useEffect(() => {
    issuesRef.current = issues
    issueSelectCallback.current = onIssueSelect
    selectionCallback.current = onSelectionChange
  }, [issues, onIssueSelect, onSelectionChange])

  useEffect(() => {
    const editor = editorRef.current
    if (editor)
      decorationsRef.current?.set(
        defaultAppearance
          ? [
              ...(showIssueBackgrounds
                ? buildIssueBackgroundDecorations(
                    issues,
                    editor.getModel()?.getLineCount() ?? 0,
                    firstLine
                  )
                : []),
              ...buildSelectedIssueDecoration(
                highlightedLine,
                highlightedStatus,
                editor.getModel()?.getLineCount() ?? 0,
                firstLine
              ),
              ...(showIssueGlyphs
                ? buildIssueGlyphDecorations(
                    issues,
                    editor.getModel()?.getLineCount() ?? 0,
                    firstLine
                  )
                : [])
            ]
          : buildIssueDecorations(
              issues,
              selectedIssueId,
              editor.getModel()?.getLineCount() ?? 0,
              firstLine
            )
      )
  }, [
    defaultAppearance,
    file,
    firstLine,
    highlightedLine,
    highlightedStatus,
    issues,
    selectedIssueId,
    showIssueGlyphs,
    showIssueBackgrounds
  ])

  useEffect(() => {
    const editor = editorRef.current
    if (!revealLine || !editorReady || !editor) return
    const lineNumber = Math.max(1, revealLine - modelSource.current.firstLine + 1)
    replacingModel.current = true
    if (defaultAppearance) editor.setPosition({ lineNumber, column: 1 })
    editor.layout()
    editor.revealLineInCenter(lineNumber)
    replacingModel.current = false
    if (viewportCallback.current) viewportCallback.current(revealLine, revealLine)
  }, [defaultAppearance, editorReady, file, revealLine, revealRequest, selectedIssueId])

  useEffect(() => {
    const editor = editorRef.current
    if (!editorReady || !editor || !selection?.code || formOpen) {
      setActionTop(null)
      return
    }
    const updatePosition = () => {
      const position = editor.getScrolledVisiblePosition({
        lineNumber: selection.endLine ?? selection.line,
        column: selection.endColumn ?? 1
      })
      const viewportHeight = editor.getLayoutInfo().height
      if (!position || position.top < 0 || position.top + position.height > viewportHeight) {
        setActionTop(null)
        return
      }
      setActionTop(
        position.top + position.height + 40 > viewportHeight
          ? Math.max(4, position.top - 34)
          : position.top + position.height + 4
      )
    }
    updatePosition()
    const scroll = editor.onDidScrollChange(updatePosition)
    const layout = editor.onDidLayoutChange(updatePosition)
    return () => {
      scroll.dispose()
      layout.dispose()
    }
  }, [editorReady, file, formOpen, selection])

  const onMount: OnMount = (editor) => {
    editorRef.current = editor
    modelSource.current = { firstLine, value }
    setEditorReady(true)
    decorationsRef.current = editor.createDecorationsCollection(
      defaultAppearance
        ? [
            ...(showIssueBackgrounds
              ? buildIssueBackgroundDecorations(
                  issues,
                  editor.getModel()?.getLineCount() ?? 0,
                  firstLine
                )
              : []),
            ...buildSelectedIssueDecoration(
              highlightedLine,
              highlightedStatus,
              editor.getModel()?.getLineCount() ?? 0,
              firstLine
            ),
            ...(showIssueGlyphs
              ? buildIssueGlyphDecorations(
                  issues,
                  editor.getModel()?.getLineCount() ?? 0,
                  firstLine
                )
              : [])
          ]
        : buildIssueDecorations(
            issues,
            selectedIssueId,
            editor.getModel()?.getLineCount() ?? 0,
            firstLine
          )
    )
    editor.onDidChangeCursorSelection(({ selection }) => {
      if (replacingModel.current) return
      const code = editor.getModel()?.getValueInRange(selection)
      selectionCallback.current(
        code?.trim()
          ? {
              code,
              line: selection.startLineNumber,
              startColumn: selection.startColumn,
              endLine: selection.endLineNumber,
              endColumn: selection.endColumn
            }
          : undefined
      )
    })
    if (onViewportChange) {
      let scrollTop = editor.getScrollTop()
      editor.onDidScrollChange((event) => {
        const direction = event.scrollTop > scrollTop ? 'after' : 'before'
        scrollTop = event.scrollTop
        if (event.scrollTopChanged) viewport(editor, direction)
      })
    }
    editor.onMouseDown(({ target, event }) => {
      const element = event.browserEvent.target
      if (
        defaultAppearance &&
        (!showIssueGlyphs ||
          !(element instanceof Element) ||
          !element.closest('.assessmentIssueGlyph'))
      )
        return
      const line = 'position' in target ? target.position?.lineNumber : undefined
      if (!line) return
      const issue = issuesRef.current.find(
        (item) => item.line === line + modelSource.current.firstLine - 1
      )
      if (issue) issueSelectCallback.current(issue.id, line + modelSource.current.firstLine - 1)
    })
  }

  return (
    <div className={styles.sourceEditorShell}>
      <Suspense fallback={<div role="status">正在加载源码编辑器…</div>}>
        <Editor
          key={file}
          height="100%"
          language={sourceLanguage(sourcePath ?? file)}
          path={file}
          theme={theme ?? (defaultAppearance ? 'vs' : 'rvport-light')}
          defaultValue={value}
          options={{
            automaticLayout: true,
            fontSize: 13,
            minimap: { enabled: false },
            lineNumbers: (line) => String(line + firstLine - 1),
            readOnly: true,
            ariaLabel: '固定源码编辑器',
            // 固定源码切段会销毁模型，禁用异步符号查询以避免取消任务泄漏。
            occurrencesHighlight: defaultAppearance ? 'off' : 'singleFile',
            glyphMargin: !defaultAppearance || showIssueGlyphs,
            renderLineHighlight: 'line',
            scrollBeyondLastLine: false,
            wordWrap: 'on'
          }}
          onMount={onMount}
        />
      </Suspense>
      {showSelectionAction && actionTop !== null && !formOpen ? (
        <button
          className={styles.selectionAction}
          style={{ top: actionTop }}
          type="button"
          onMouseDown={(event) => event.preventDefault()}
          onClick={onOpenForm}
        >
          添加待修复项
        </button>
      ) : null}
    </div>
  )
}
