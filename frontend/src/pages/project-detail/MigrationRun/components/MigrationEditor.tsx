import { lazy, type ReactNode, Suspense, useMemo, useState } from 'react'
import { Alert, Button, Modal, Segmented } from 'antd'

import { getAiMigrationManualPatchUrl } from '@/api/project/ai-migration'
import ContentState from '@/components/ContentState'
import MonacoEditor from '@/components/MonacoEditor'
import { sourceLanguage } from '@/utils/sourceLanguage'

import SourceDirectory from '../../components/SourceDirectory'
import SourcePathTree from '../../components/SourceDirectory/SourcePathTree'
import { editorError, useEditorFile, useMigrationEditor } from '../useMigrationEditor'
import MigrationViewTitle from './MigrationViewTitle'

import styles from './MigrationEditor.module.scss'

const Diff = lazy(async () => {
  const [, { DiffEditor }] = await Promise.all([
    import('@/components/MonacoEditor/configureMonaco'),
    import('@monaco-editor/react')
  ])
  return { default: DiffEditor }
})

type Mode = 'edit' | 'draft' | 'saved' | 'latest'
export default function MigrationEditor({
  projectId,
  runId,
  initialPath,
  onReturn,
  onTitleChange,
  onDirtyChange
}: {
  projectId: string
  runId: string
  initialPath?: string
  onReturn: () => void
  onTitleChange?: (title: ReactNode) => void
  onDirtyChange?: (dirty: boolean) => void
}) {
  const {
    workspace,
    base,
    drafts,
    update,
    publish,
    save,
    saved,
    manualHead,
    latestCommit,
    continueFromLatest
  } = useMigrationEditor(projectId, runId, onDirtyChange)
  const [selection, setSelection] = useState(initialPath)
  const [filter, setFilter] = useState('')
  const [onlyChanged, setOnlyChanged] = useState(false)
  const [mode, setMode] = useState<Mode>('edit')
  const [confirmLatest, setConfirmLatest] = useState(false)
  const files = workspace.data?.files
  const selected =
    [selection, selection && `source/${selection}`].find((path) => path && files?.includes(path)) ??
    files?.[0] ??
    ''
  const original = useEditorFile(projectId, runId, base, selected)
  const compareRef = mode === 'latest' ? latestCommit : mode === 'saved' ? saved?.baseCommit : ''
  const comparison = useEditorFile(projectId, runId, compareRef ?? '', selected)
  const term = filter.trim().toLowerCase()
  const filtered = useMemo(
    () => (files ?? []).filter((path) => path.toLowerCase().includes(term)),
    [files, term]
  )
  const visible = onlyChanged ? filtered.filter((path) => drafts.has(path)) : filtered
  const draft = drafts.get(selected)
  const canCompare = Boolean(
    mode === 'draft' || (mode === 'saved' && saved) || (mode === 'latest' && latestCommit)
  )
  const originalText = mode === 'saved' ? comparison.data : original.data
  const modifiedText =
    mode === 'latest'
      ? comparison.data
      : mode === 'draft'
        ? (draft ?? original.data)
        : original.data

  return (
    <section className={styles.editor} aria-label="Web IDE">
      <Modal
        title="改用最新版本作为编辑起点？"
        open={confirmLatest}
        okText="保留草稿并继续"
        cancelText="继续比对"
        onCancel={() => setConfirmLatest(false)}
        onOk={() => {
          continueFromLatest()
          setMode('edit')
          setConfirmLatest(false)
        }}
      >
        <p>保留你的草稿。再次保存时，草稿中的文件会替换最新提交中的对应文件。</p>
      </Modal>
      <header className={styles.toolbar}>
        <MigrationViewTitle
          backLabel="返回迁移结果"
          title="编辑修复结果"
          disabled={save.isPending}
          onBack={onReturn}
          onTitleChange={onTitleChange}
        />
        {base ? (
          <dl className={styles.revision}>
            <dt>编辑基准</dt>
            <dd>
              <code title={base}>{base.slice(0, 8)}</code>
            </dd>
          </dl>
        ) : null}
        <div className={styles.actions}>
          {manualHead ? (
            <Button type="text" href={getAiMigrationManualPatchUrl(runId, manualHead)}>
              下载人工补丁
            </Button>
          ) : null}
          <Button
            type="primary"
            onClick={publish}
            disabled={!drafts.size || Boolean(latestCommit)}
            loading={save.isPending}
          >
            保存为修复提交
          </Button>
        </div>
      </header>
      {save.isError ? (
        <Alert
          type={latestCommit ? 'warning' : 'error'}
          title={
            latestCommit
              ? `起始版本已更新至 ${latestCommit.slice(0, 8)}，草稿已保留。请比对最新版本。`
              : (editorError(save.error)?.message ?? '保存失败，草稿已保留。')
          }
          action={
            latestCommit ? (
              <Button
                size="small"
                onClick={() => (mode === 'latest' ? setConfirmLatest(true) : setMode('latest'))}
              >
                {mode === 'latest' ? '使用最新版本继续' : '比对最新版本'}
              </Button>
            ) : undefined
          }
        />
      ) : saved && !drafts.size ? (
        <Alert
          type="success"
          title={`已保存人工修复提交 ${saved.commit.slice(0, 8)}`}
          action={
            <Button size="small" onClick={() => setMode('saved')}>
              查看提交差异
            </Button>
          }
        />
      ) : null}
      {workspace.isPending ? (
        <ContentState kind="loading" description="正在读取修复工作区" />
      ) : workspace.isError && !files ? (
        <ContentState
          kind="error"
          description={editorError(workspace.error)?.message ?? '修复工作区读取失败'}
        >
          <Button onClick={() => void workspace.refetch()}>重新读取</Button>
        </ContentState>
      ) : (
        <div className={styles.workbench}>
          <aside className={styles.sidebar} aria-label="源码文件">
            <SourceDirectory
              heading="源码目录"
              hint={`${files?.length ?? 0} 个文件`}
              compact
              search={{
                value: filter,
                onChange: setFilter,
                onSearch: setFilter
              }}
              actions={
                <Button
                  type={onlyChanged ? 'default' : 'text'}
                  size="small"
                  aria-pressed={onlyChanged}
                  onClick={() => setOnlyChanged(!onlyChanged)}
                >
                  待保存 {drafts.size} 个文件
                </Button>
              }
            >
              {visible.length ? (
                <SourcePathTree
                  key={`${term}:${onlyChanged}`}
                  paths={visible}
                  flat={Boolean(term)}
                  selectedPath={selected}
                  onSelect={setSelection}
                  renderFileIndicator={(path) =>
                    drafts.has(path) ? (
                      <span className={styles.unsaved} aria-label="未保存">
                        ●
                      </span>
                    ) : null
                  }
                />
              ) : (
                <ContentState description="没有匹配的文件" compact />
              )}
            </SourceDirectory>
          </aside>
          <div className={styles.code}>
            <div className={styles.fileHeader}>
              <code title={selected}>{selected}</code>
              <Segmented<Mode>
                aria-label="源码视图"
                size="small"
                value={mode}
                onChange={setMode}
                options={[
                  { label: '编辑', value: 'edit' },
                  { label: '预览草稿', value: 'draft' },
                  ...(mode === 'saved' ? [{ label: '提交差异', value: 'saved' as const }] : []),
                  ...(mode === 'latest' ? [{ label: '最新版本', value: 'latest' as const }] : [])
                ]}
              />
            </div>
            <div className={styles.codeBody}>
              {!selected ? (
                <ContentState description="修复工作区中没有可编辑文件" />
              ) : original.isError || (canCompare && compareRef && comparison.isError) ? (
                <ContentState
                  kind="error"
                  description={
                    editorError(original.error ?? comparison.error)?.message ?? '文件内容读取失败'
                  }
                >
                  <Button onClick={() => void (original.isError ? original : comparison).refetch()}>
                    重试
                  </Button>
                </ContentState>
              ) : canCompare && originalText !== undefined && modifiedText !== undefined ? (
                <Suspense fallback={<ContentState kind="loading" description="正在载入差异" />}>
                  <Diff
                    key={`${selected}:${mode}`}
                    height="100%"
                    language={sourceLanguage(selected)}
                    theme="github-light"
                    original={originalText}
                    modified={modifiedText}
                    options={{ automaticLayout: true, readOnly: true, renderSideBySide: false }}
                  />
                </Suspense>
              ) : mode === 'edit' && original.data !== undefined ? (
                <MonacoEditor
                  key={`${base}:${selected}`}
                  ariaLabel="源码编辑器"
                  value={draft ?? original.data}
                  readOnly={save.isPending}
                  language={sourceLanguage(selected)}
                  theme="github-light"
                  onChange={(next) => update(selected, next, original.data!)}
                />
              ) : (
                <ContentState kind="loading" description="正在读取源码" />
              )}
            </div>
          </div>
        </div>
      )}
    </section>
  )
}
