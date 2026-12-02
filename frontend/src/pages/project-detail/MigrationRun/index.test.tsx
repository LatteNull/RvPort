import { MemoryRouter } from 'react-router'
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError } from 'axios'
import { beforeEach, expect, it, vi } from 'vitest'

import { renderWithQueryClient } from '@/test/test-utils'
import type { ProjectWorkflowStageStatus } from '@/types/project'

import { projectQueryKeys } from '../queryKeys'
import MigrationRun from '.'
import { makeMigrationRun, makeMigrationTask, samplePatch, sampleResult } from './testFixtures'

const api = vi.hoisted(() => ({
  run: vi.fn(),
  artifact: vi.fn(),
  task: vi.fn(),
  cancel: vi.fn(),
  history: vi.fn(),
  historyFile: vi.fn(),
  editor: vi.fn(),
  file: vi.fn(),
  save: vi.fn(),
  breakpoint: vi.fn()
}))
vi.mock('antd', async (importOriginal) => ({
  ...(await importOriginal<typeof import('antd')>()),
  Grid: { useBreakpoint: api.breakpoint }
}))
vi.mock('@/api/project/ai-migration', () => ({
  getAiMigrationRun: api.run,
  getAiMigrationHistory: api.history,
  getAiMigrationRepoFile: api.historyFile,
  getAiMigrationEditor: api.editor,
  getAiMigrationEditorFile: api.file,
  saveAiMigrationEdits: api.save,
  getAiMigrationManualPatchUrl: (id: string, commit: string) =>
    `/api/ai-migrations/${id}/editor/commits/${commit}/patch?download=true`,
  getAiMigrationArtifactContent: api.artifact,
  getAiMigrationArtifactDownloadUrl: (id: string, kind: string, version: number) =>
    `/api/ai-migrations/${id}/artifacts/${kind}/download?artifactVersion=${version}`
}))
vi.mock('@/api/project/build-validation', () => ({ getProjectTask: api.task }))
vi.mock('@/api/project/task', () => ({ cancelProjectTask: api.cancel }))
vi.mock('@/components/MonacoEditor/configureMonaco', () => ({}))
vi.mock('@/components/MonacoEditor', () => ({
  default: ({
    value,
    onChange,
    readOnly
  }: {
    value: string
    onChange: (value: string) => void
    readOnly: boolean
  }) => (
    <textarea
      aria-label="源码编辑器"
      value={value}
      readOnly={readOnly}
      onChange={(event) => onChange(event.target.value)}
    />
  )
}))
vi.mock('@monaco-editor/react', () => ({
  DiffEditor: ({
    modified,
    original,
    language,
    theme,
    options
  }: {
    modified: string
    original: string
    language: string
    theme: string
    options: { readOnly: boolean; renderSideBySide: boolean }
  }) => (
    <div
      data-testid="migration-monaco"
      data-readonly={options.readOnly}
      data-language={language}
      data-theme={theme}
    >
      <pre>{original}</pre>
      <pre>{modified}</pre>
    </div>
  )
}))
vi.mock('../StageDrawer/components/TaskLogPanel', () => ({
  TaskLogPanel: ({ taskId }: { taskId: string }) => <div>日志 {taskId}</div>
}))

const artifacts = [
  { id: 'artifact-diff', artifactType: 'MIGRATION_DIFF_V1' },
  { id: 'artifact-result', artifactType: 'MIGRATION_RESULT_V1' }
]
const completed = () =>
  makeMigrationRun({
    status: 'SUCCEEDED',
    doneCount: 1,
    falsePositiveCount: 1,
    summary: { artifactVersion: 1 },
    artifacts
  })
const render = (search = '', workflowStages?: ProjectWorkflowStageStatus[]) =>
  renderWithQueryClient(
    <MemoryRouter initialEntries={[`/projects/project-1/workflow/manual/runs/run-1${search}`]}>
      <MigrationRun
        projectId="project-1"
        runId="run-1"
        activeSourceId="source-1"
        workflowStages={workflowStages}
      />
    </MemoryRouter>
  )

async function openDownloads() {
  await userEvent.click(await screen.findByRole('button', { name: '下载产物' }))
  return within(await screen.findByRole('menu'))
}

beforeEach(() => {
  vi.resetAllMocks()
  api.breakpoint.mockReturnValue({ xl: true })
  api.task.mockResolvedValue(makeMigrationTask())
  api.run.mockResolvedValue(completed())
  api.history.mockResolvedValue([])
  api.artifact.mockImplementation(async (_, kind) => ({
    kind,
    content: kind === 'diff' ? samplePatch : sampleResult,
    truncated: false
  }))
})

it('shows version history on entry and refreshes the commits when the workspace is ready', async () => {
  api.run.mockResolvedValue(makeMigrationRun())
  api.history.mockRejectedValue({ isAxiosError: true, response: { status: 409 } })
  const { queryClient } = render()
  const history = await screen.findByRole('region', { name: '运行版本历史' })
  expect(await within(history).findByText('版本历史将在迁移工作区就绪后显示')).toBeVisible()
  expect(
    screen.queryByRole('button', { name: /查看版本历史|收起版本历史/ })
  ).not.toBeInTheDocument()

  api.run.mockResolvedValue(completed())
  api.history.mockResolvedValue([
    { hash: 'head', shortHash: 'head', label: '运行成功', structured: true, current: true },
    { hash: 'base', shortHash: 'base', label: '基线初始化', structured: true, current: false }
  ])
  api.historyFile.mockResolvedValue('int baseline;')
  await act(() =>
    queryClient.invalidateQueries({
      queryKey: projectQueryKeys.aiMigrationRun('project-1', 'run-1'),
      exact: true
    })
  )
  const version = await within(history).findByRole('combobox', { name: '历史提交' })
  expect(within(history).queryByRole('button', { name: '查看该版本文件' })).not.toBeInTheDocument()
  await userEvent.click(version)
  await userEvent.click(await screen.findByText('base · 基线初始化'))
  await userEvent.click(within(history).getByRole('button', { name: '查看该版本文件' }))
  expect(await screen.findByText('int baseline;')).toBeInTheDocument()
})

it('enables the full source and patch series downloads only when the run publishes them', async () => {
  api.run.mockResolvedValue(completed())
  const page = render()
  await waitFor(() => expect(screen.getByRole('button', { name: '下载产物' })).toBeEnabled())
  const downloads = await openDownloads()
  expect(downloads.getByRole('menuitem', { name: '下载完整源码' })).toHaveAttribute(
    'aria-disabled',
    'true'
  )
  expect(downloads.getByRole('menuitem', { name: '下载补丁序列' })).toHaveAttribute(
    'aria-disabled',
    'true'
  )
  api.run.mockResolvedValue({
    ...completed(),
    summary: { artifactVersion: 3 },
    artifacts: [
      ...artifacts,
      { id: 'diff-v3', artifactType: 'MIGRATION_DIFF_V3' },
      { id: 'source-v3', artifactType: 'MIGRATION_SOURCE_V3' },
      { id: 'series-v3', artifactType: 'MIGRATION_PATCH_SERIES_V3' }
    ]
  })
  await act(() =>
    page.queryClient.invalidateQueries({
      queryKey: projectQueryKeys.aiMigrationRun('project-1', 'run-1')
    })
  )
  expect(await downloads.findByRole('link', { name: '下载完整源码' })).toHaveAttribute(
    'href',
    '/api/ai-migrations/run-1/artifacts/source/download?artifactVersion=3'
  )
  expect(downloads.getByRole('link', { name: '下载补丁序列' })).toHaveAttribute(
    'href',
    '/api/ai-migrations/run-1/artifacts/patch-series/download?artifactVersion=3'
  )
  expect(await downloads.findByRole('link', { name: '下载补丁' })).toHaveAttribute(
    'href',
    '/api/ai-migrations/run-1/artifacts/diff/download?artifactVersion=3'
  )
  expect(downloads.getByRole('link', { name: '下载逐条结论' })).toHaveAttribute(
    'href',
    '/api/ai-migrations/run-1/artifacts/result/download?artifactVersion=3'
  )
  expect(api.artifact).toHaveBeenCalledWith('run-1', 'diff', 3)
})

it('does not fall back when the published version is missing its patch and source', async () => {
  api.run.mockResolvedValue({
    ...completed(),
    summary: { artifactVersion: 2 },
    artifacts: [
      ...artifacts,
      { id: 'source-v1', artifactType: 'MIGRATION_SOURCE_V1' },
      { id: 'unversioned-diff', artifactType: 'MIGRATION_DIFF' }
    ]
  })
  render()
  expect(await screen.findByText('暂未找到补丁')).toBeVisible()
  await waitFor(() => expect(api.artifact).toHaveBeenCalledWith('run-1', 'result', 2))
  expect(api.artifact).toHaveBeenCalledTimes(1)
  expect(screen.queryByRole('button', { name: '编辑修复结果' })).not.toBeInTheDocument()
})

it('shows active migration progress when there is no associated KB scan', async () => {
  api.run.mockResolvedValue(makeMigrationRun({ scanRunId: null }))
  api.task.mockResolvedValue(makeMigrationTask({ message: '正在生成迁移补丁' }))
  render()
  const activity = await screen.findByRole('region', { name: '运行流程' })
  expect(await within(activity).findByText('正在生成迁移补丁')).toBeVisible()
  expect(within(activity).queryByText(/关联扫描/)).not.toBeInTheDocument()
})

it('updates in place on completion and keeps the activity and focus', async () => {
  api.run.mockResolvedValue(makeMigrationRun())
  api.task.mockResolvedValue(makeMigrationTask({ message: '正在生成迁移补丁' }))
  const { queryClient } = render()
  const activity = await screen.findByRole('region', { name: '运行流程' })
  const taskRecord = await within(activity).findByText('任务记录')
  expect(within(activity).getByText('发起 AI 迁移')).toBeInTheDocument()
  expect(within(activity).queryByText(/scan-1|关联扫描/)).not.toBeInTheDocument()
  const liveReply = within(activity).getByText('迁移进行中').closest('li')!
  expect(within(liveReply).getByText('正在生成迁移补丁')).toBeVisible()
  expect(taskRecord.closest('details')).not.toHaveAttribute('open')
  await userEvent.click(taskRecord)
  expect(within(liveReply).getByText('任务已排队')).toBeVisible()
  expect(within(liveReply).getByText('开始执行迁移')).toBeVisible()
  expect(within(activity).queryByText('AI 迁移完成')).not.toBeInTheDocument()
  expect(within(liveReply).getByText('迁移进行中')).toHaveAttribute('role', 'status')
  expect(screen.queryByRole('region', { name: '文件审阅' })).not.toBeInTheDocument()
  expect(screen.queryByRole('complementary', { name: '文件列表' })).not.toBeInTheDocument()
  activity.focus()
  activity.scrollTop = 40
  expect(screen.getByRole('button', { name: '下载产物' })).toBeDisabled()
  expect(api.artifact).not.toHaveBeenCalled()
  api.run.mockResolvedValue(completed())
  api.task.mockResolvedValue(makeMigrationTask({ status: 'SUCCEEDED' }))
  await act(() =>
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations('project-1') })
  )
  const card = await screen.findByRole('region', { name: '迁移变更' })
  expect(card.compareDocumentPosition(activity) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(within(card).getByText('2 个文件有改动')).toBeVisible()
  const fileEntry = within(card).getByRole('button', { name: 'a/main.c' })
  expect(within(fileEntry).getByText('main.c')).toBeVisible()
  expect(within(fileEntry).getByText('a/')).toBeVisible()
  expect(fileEntry).toHaveAttribute('title', 'a/main.c')
  expect(within(card).getByText('2 条结论')).toBeVisible()
  expect(within(card).getByText('+2')).toBeVisible()
  expect(within(card).getByText('−2')).toBeVisible()
  expect(within(activity).getByText('AI 迁移完成')).toBeInTheDocument()
  expect(screen.queryByText('迁移进行中')).not.toBeInTheDocument()
  expect(screen.queryByTestId('migration-monaco')).not.toBeInTheDocument()
  expect(activity).toHaveFocus()
  expect(screen.getByRole('region', { name: '运行流程' })).toBe(activity)
  expect(activity.scrollTop).toBe(40)
  const downloads = await openDownloads()
  expect(downloads.getByRole('link', { name: '下载补丁' })).toHaveAttribute(
    'href',
    '/api/ai-migrations/run-1/artifacts/diff/download?artifactVersion=1'
  )
})

it('keeps earlier activity in view until the user returns to the latest record', async () => {
  api.run.mockResolvedValue(makeMigrationRun())
  api.task.mockResolvedValue(makeMigrationTask({ message: '正在读取源码' }))
  const { queryClient } = render()
  const activity = await screen.findByRole('region', { name: '运行流程' })
  await within(activity).findByText('正在读取源码')
  let height = 500
  let top = 300
  Object.defineProperties(activity, {
    clientHeight: { value: 200 },
    scrollHeight: { get: () => height },
    scrollTop: {
      get: () => top,
      set: (value: number) => (top = Math.min(value, height - activity.clientHeight))
    }
  })

  const publish = async (message: string) => {
    height += 80
    api.task.mockResolvedValue(makeMigrationTask({ message }))
    await act(() =>
      queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations('project-1') })
    )
    await within(activity).findByText(message)
  }

  await publish('正在读取构建配置')
  await waitFor(() => expect(activity.scrollTop).toBe(380))
  expect(screen.queryByRole('button', { name: '回到最新' })).not.toBeInTheDocument()

  activity.scrollTop = 60
  fireEvent.scroll(activity)
  expect(await screen.findByRole('button', { name: '回到最新' })).toBeVisible()
  expect(screen.queryByText('有新记录')).not.toBeInTheDocument()

  await publish('正在生成迁移补丁')
  expect(await screen.findByText('有新记录')).toHaveAttribute('role', 'status')
  expect(activity.scrollTop).toBe(60)

  await userEvent.click(screen.getByRole('button', { name: '回到最新' }))
  expect(activity.scrollTop).toBe(460)
  expect(activity).toHaveFocus()
  expect(screen.queryByText('有新记录')).not.toBeInTheDocument()

  await publish('正在发布迁移产物')
  await waitFor(() => expect(activity.scrollTop).toBe(540))
  expect(screen.queryByRole('button', { name: '回到最新' })).not.toBeInTheDocument()
})

it('groups the migration record and validation links into collapsible workflow steps', async () => {
  render('', [
    { id: 'build', status: 'DONE' },
    { id: 'test', status: 'PENDING', canStart: true }
  ])
  expect(await screen.findByText('迁移完成')).toBeVisible()
  expect(screen.getByText('1 条已迁移，1 条无需迁移')).toBeVisible()
  expect(screen.queryByText('运行信息')).not.toBeInTheDocument()
  const flow = within(screen.getByRole('region', { name: '运行流程' }))
  expect(flow.getByText('2 / 3 完成')).toBeVisible()
  const migration = flow.getByRole('button', { name: 'AI 迁移 已完成' })
  expect(migration).toHaveAttribute('aria-expanded', 'true')
  expect(flow.getByText('AI 迁移完成')).toBeVisible()
  await userEvent.click(migration)
  expect(flow.queryByRole('list', { name: '迁移执行记录' })).not.toBeInTheDocument()
  await userEvent.click(migration)
  const build = flow.getByRole('button', { name: '构建验证 已完成' })
  expect(build).toHaveAttribute('aria-expanded', 'false')
  expect(flow.queryByRole('link', { name: '前往构建验证' })).not.toBeInTheDocument()
  await userEvent.click(build)
  const buildPanel = within(document.getElementById(build.getAttribute('aria-controls')!)!)
  expect(buildPanel.getByRole('link', { name: '前往构建验证' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/build'
  )
  expect(buildPanel.getByText('使用项目当前启用的源码')).toBeVisible()
  await userEvent.click(flow.getByRole('button', { name: '自动化测试 就绪' }))
  expect(flow.getByRole('link', { name: '前往自动化测试' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/test'
  )
  await userEvent.click(await screen.findByRole('button', { name: '查看审查' }))
  const review = within(screen.getByRole('region', { name: '文件审阅' }))
  expect(flow.getByRole('link', { name: '前往自动化测试' })).toBeVisible()
  const path = await review.findByText('a/main.c')
  const actions = review.getByRole('group', { name: '文件审阅内容' })
  expect(path.closest('header')).toContainElement(actions)
})

it('does not offer validation of the current project source on a historical migration result', async () => {
  api.run.mockResolvedValue({ ...completed(), sourceRevisionId: 'historical-source' })
  render()
  expect(await screen.findByText('历史源码')).toBeVisible()
  expect(screen.queryByRole('button', { name: /构建验证|自动化测试/ })).not.toBeInTheDocument()
})

it('searches full paths, distinguishes same-name files and preserves the view while switching files', async () => {
  const user = userEvent.setup()
  render('?view=review')
  expect(await screen.findByTestId('migration-monaco')).toHaveTextContent('a_new')
  expect(screen.getByTestId('migration-monaco')).toHaveAttribute('data-theme', 'github-light')
  expect(screen.getByTestId('migration-monaco')).toHaveAttribute('data-language', 'cpp')
  expect(screen.getByTestId('migration-monaco')).toHaveAttribute('data-readonly', 'true')
  await user.click(screen.getByText('并排', { exact: true }))
  expect(screen.getByRole('region', { name: '并排代码差异' })).toBeInTheDocument()
  const filter = screen.getByRole('searchbox', { name: '搜索源码文件' })
  await user.type(filter, 'b/main.c{Enter}')
  const directory = within(screen.getByRole('complementary', { name: '文件列表' }))
  await user.click(await directory.findByTitle('b/main.c'))
  expect(await screen.findByRole('button', { name: 'b/main.c' })).toHaveAttribute(
    'aria-current',
    'true'
  )
  expect(screen.getByTestId('migration-monaco')).toHaveTextContent('b_new')
  expect(screen.getByRole('region', { name: '并排代码差异' })).toBeInTheDocument()
  await user.click(await screen.findByText('逐条结论（1）'))
  expect(screen.getByText('此分支已支持 RISC-V')).toBeInTheDocument()
  await user.clear(filter)
  await user.type(filter, 'a/main.c{Enter}')
  await user.click(await screen.findByRole('button', { name: 'a/main.c' }))
  expect(await screen.findByText('改用可移植的位操作')).toBeInTheDocument()
})

it('uses a collapsible file picker and only the single-column diff at narrow widths', async () => {
  api.breakpoint.mockReturnValue({ xl: false })
  render('?view=review')
  expect(await screen.findByRole('region', { name: '单列代码差异' })).toBeInTheDocument()
  expect(screen.queryByRole('searchbox', { name: '搜索源码文件' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '选择文件' }))
  expect(screen.getByRole('searchbox', { name: '搜索源码文件' })).toBeVisible()
  expect(screen.queryByText('并排', { exact: true })).not.toBeInTheDocument()
})

it('enables downloads independently and lets the user retry artifact errors', async () => {
  api.artifact.mockImplementation(async (_, kind) => {
    if (kind === 'result') throw new Error('network')
    return { kind, content: '', truncated: false }
  })
  render()
  expect(await screen.findByText('本次未修改源码')).toBeInTheDocument()
  expect(await screen.findByText('逐条结论读取失败')).toBeInTheDocument()
  const downloads = await openDownloads()
  expect(downloads.getByRole('link', { name: '下载补丁' })).toBeInTheDocument()
  expect(downloads.getByRole('menuitem', { name: '下载逐条结论' })).toHaveAttribute(
    'aria-disabled',
    'true'
  )
  api.artifact.mockResolvedValue({ kind: 'result', content: sampleResult, truncated: false })
  await userEvent.click(screen.getByRole('button', { name: /^重\s*试$/ }))
  await userEvent.click(await screen.findByRole('button', { name: '查看结论' }))
  expect(await screen.findByText('改用可移植的位操作')).toBeInTheDocument()
  expect((await openDownloads()).getByRole('link', { name: '下载逐条结论' })).toBeInTheDocument()
  const files = within(screen.getByRole('complementary', { name: '文件列表' }))
  await userEvent.click(files.getByText(/未关联文件的结论/))
  expect(await screen.findByText('需核对目标依赖版本')).toBeInTheDocument()
  expect(screen.queryByText(/条待处理/)).not.toBeInTheDocument()
})

it('handles missing, truncated and forbidden artifacts', async () => {
  api.run.mockResolvedValueOnce(completed()).mockResolvedValue(completed())
  api.artifact.mockImplementation(async (_, kind) => {
    if (kind === 'diff') throw Object.assign(new AxiosError(), { response: { status: 403 } })
    return { kind, content: sampleResult.slice(0, 50), truncated: true }
  })
  const { queryClient } = render()
  expect(await screen.findByText('没有权限读取补丁')).toBeInTheDocument()
  expect(await screen.findByText('逐条结论预览已截断，可在概览下载完整文件。')).toBeInTheDocument()
  const downloads = await openDownloads()
  expect(downloads.getByRole('menuitem', { name: '下载补丁' })).toHaveAttribute(
    'aria-disabled',
    'true'
  )
  expect(downloads.getByRole('link', { name: '下载逐条结论' })).toBeInTheDocument()
  api.run.mockResolvedValue(makeMigrationRun({ status: 'SUCCEEDED' }))
  await act(() =>
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations('project-1') })
  )
  expect(await screen.findByText('暂未找到逐条结论')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '下载产物' })).toBeDisabled()
})

it('opens a specific file from the expanded card and returns to the same reading position', async () => {
  const user = userEvent.setup()
  const patch = ['a', 'b', 'c', 'd']
    .map((folder) =>
      samplePatch.split('diff -ruN baseline/b')[0].trimEnd().replaceAll('/a/', `/${folder}/`)
    )
    .join('\n')
  api.artifact.mockImplementation(async (_, kind) => ({
    kind,
    content: kind === 'diff' ? patch : sampleResult,
    truncated: false
  }))
  render()
  const activity = await screen.findByRole('region', { name: '运行流程' })
  const card = within(await screen.findByRole('region', { name: '迁移变更' }))
  expect(card.getAllByRole('listitem')).toHaveLength(3)
  await user.click(card.getByRole('button', { name: '再显示 1 个文件' }))
  activity.scrollTop = 90
  const opener = card.getByRole('button', { name: 'd/main.c' })
  await user.click(opener)
  const review = await screen.findByRole('region', { name: '文件审阅' })
  expect(review).toHaveFocus()
  expect(within(review).getByTitle('d/main.c')).toBeVisible()
  const directory = within(screen.getByRole('complementary', { name: '文件列表' }))
  expect(directory.getByTitle('d/main.c')).toHaveAttribute('aria-current', 'true')
  await user.click(within(review).getByRole('button', { name: '返回运行概览' }))
  expect(activity.scrollTop).toBe(90)
  expect(opener).toHaveFocus()
  await user.click(card.getByRole('button', { name: '查看审查' }))
  expect(
    within(await screen.findByRole('region', { name: '文件审阅' })).getByTitle('d/main.c')
  ).toBeVisible()
})

it('keeps queued and syncing runs in the timeline until artifacts arrive', async () => {
  api.run.mockResolvedValue(makeMigrationRun({ status: 'QUEUED' }))
  api.task.mockResolvedValue(makeMigrationTask({ status: 'QUEUED', startedAt: null }))
  const { queryClient } = render()
  expect(await screen.findByText('任务排队中')).toBeVisible()
  expect(screen.queryByRole('region', { name: '文件审阅' })).not.toBeInTheDocument()
  api.task.mockResolvedValue(makeMigrationTask({ status: 'SUCCEEDED' }))
  await act(() =>
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations('project-1') })
  )
  expect(await screen.findByText('正在同步本次迁移的产物…')).toBeVisible()
  expect(screen.queryByRole('button', { name: '查看审查' })).not.toBeInTheDocument()
  api.run.mockResolvedValue(completed())
  await act(() =>
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations('project-1') })
  )
  expect(await screen.findByRole('button', { name: '查看审查' })).toBeVisible()
  expect(screen.queryByRole('region', { name: '文件审阅' })).not.toBeInTheDocument()
})

it('does not load a foreign project artifact or task', async () => {
  api.run.mockResolvedValue(
    makeMigrationRun({ projectId: 'other', status: 'SUCCEEDED', artifacts })
  )
  render()
  expect(await screen.findByText('此运行不属于当前项目')).toBeInTheDocument()
  expect(api.task).not.toHaveBeenCalled()
  expect(api.artifact).not.toHaveBeenCalled()
})

it('keeps the timeout state and original source while allowing a new run', async () => {
  api.run.mockResolvedValue(makeMigrationRun({ sourceRevisionId: 'old', status: 'TIMEOUT' }))
  api.task.mockResolvedValue(makeMigrationTask({ status: 'RUNNING', errorMessage: '执行器超时' }))
  render()
  expect(await screen.findByText('历史源码')).toBeInTheDocument()
  expect(await screen.findByText('执行器超时')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: '重新发起迁移' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/manual'
  )
  expect(screen.getByRole('button', { name: '下载产物' })).toBeDisabled()
})

it('counts pending conclusions and offers navigation to the exact report and regeneration', async () => {
  api.run.mockResolvedValue({
    ...completed(),
    reportId: 'input-report',
    doneCount: 0,
    falsePositiveCount: 1,
    pendingCount: 2
  })
  render()
  expect(await screen.findByText('0 条已迁移，1 条无需迁移，2 条待处理')).toBeVisible()
  expect(await screen.findByText('3 条结论')).toBeVisible()
  expect(screen.getByRole('link', { name: '查看输入报告' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/report?reportId=input-report'
  )
  expect(screen.getByRole('link', { name: '重新生成评估' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/report?regenerate=1'
  )
})

it('cancels only after confirmation and shows the task terminal state', async () => {
  const user = userEvent.setup()
  api.run.mockResolvedValue(makeMigrationRun({ status: 'RUNNING' }))
  api.task.mockResolvedValue(makeMigrationTask({ status: 'RUNNING' }))
  api.cancel.mockImplementation(async () => {
    const cancelled = makeMigrationTask({ status: 'CANCELLED' })
    api.task.mockResolvedValue(cancelled)
    return cancelled
  })
  render()
  await user.click(await screen.findByRole('button', { name: '中断迁移' }))
  expect(api.cancel).not.toHaveBeenCalled()
  await user.click(await screen.findByRole('button', { name: '确认中断' }))
  expect(await screen.findByText('AI 迁移已取消')).toBeVisible()
  expect(api.cancel).toHaveBeenCalledWith('task-1', { suppressErrorToast: true })
  expect(screen.queryByRole('button', { name: '中断迁移' })).not.toBeInTheDocument()
})

it('keeps a running task available after cancellation is denied', async () => {
  const user = userEvent.setup()
  api.run.mockResolvedValue(makeMigrationRun({ status: 'RUNNING' }))
  api.task.mockResolvedValue(makeMigrationTask({ status: 'RUNNING' }))
  api.cancel.mockRejectedValue({ isAxiosError: true, response: { status: 403 } })
  render()
  await user.click(await screen.findByRole('button', { name: '中断迁移' }))
  await user.click(await screen.findByRole('button', { name: '确认中断' }))
  expect(await screen.findByText('没有权限中断此迁移。')).toBeVisible()
  expect(screen.getByText('迁移进行中')).toBeVisible()
  expect(await screen.findByRole('button', { name: '中断迁移' })).toBeEnabled()
})

it('offers the assessment recovery action for a stale migration input', async () => {
  api.run.mockResolvedValue(makeMigrationRun({ status: 'FAILED' }))
  api.task.mockResolvedValue(
    makeMigrationTask({ status: 'FAILED', errorCode: 'AI_MIGRATION_REPORT_STALE' })
  )
  render()
  expect(await screen.findByRole('link', { name: '重新生成评估' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/report?regenerate=1'
  )
})

it('opens a full source workspace for an empty AI patch and saves an independent multi-file commit', async () => {
  const user = userEvent.setup()
  const base = 'a'.repeat(40)
  const commit = 'b'.repeat(40)
  api.run.mockResolvedValue({
    ...completed(),
    doneCount: 0,
    falsePositiveCount: 8,
    artifacts: [...artifacts, { id: 'source', artifactType: 'MIGRATION_SOURCE_V1' }]
  })
  api.artifact.mockImplementation(async (_, kind) => ({
    kind,
    content: kind === 'diff' ? '' : sampleResult,
    truncated: false
  }))
  api.editor.mockResolvedValue({ head: base, aiCommit: base, files: ['lib/main.c', 'lib/util.c'] })
  api.file.mockImplementation(async (_, __, path) => `/* ${path} */\n`)
  api.save.mockResolvedValue({ baseCommit: base, commit })
  render()

  const summary = within(await screen.findByRole('region', { name: '迁移变更' }))
  expect(summary.getByText('本次未修改源码')).toBeInTheDocument()
  expect(summary.getByText('8 条结论')).toBeInTheDocument()
  expect(screen.getByText('8 条均无需迁移')).toBeVisible()
  expect(screen.getByRole('link', { name: '查看当前评估' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/report'
  )
  expect(summary.getByRole('button', { name: '查看结论' })).toBeVisible()
  await user.click(screen.getByRole('button', { name: '编辑修复结果' }))
  const first = await screen.findByRole('textbox', { name: '源码编辑器' })
  expect(first).toHaveValue('/* lib/main.c */\n')
  fireEvent.change(first, { target: { value: 'int main(void) { return 0; }\n' } })
  const editor = screen.getByRole('region', { name: 'Web IDE' })
  const directory = within(editor).getByRole('navigation', { name: '源码目录树' })
  const folder = within(directory).getByRole('button', { name: 'lib' })
  expect(folder).toHaveAttribute('aria-expanded', 'true')
  await user.click(folder)
  expect(within(directory).queryByTitle('lib/util.c')).not.toBeInTheDocument()
  await user.click(folder)
  await user.click(within(directory).getByTitle('lib/util.c'))
  await waitFor(() =>
    expect(screen.getByRole('textbox', { name: '源码编辑器' })).toHaveValue('/* lib/util.c */\n')
  )
  fireEvent.change(screen.getByRole('textbox', { name: '源码编辑器' }), {
    target: { value: 'int x;\n' }
  })
  await user.click(within(directory).getByTitle('lib/main.c'))
  await waitFor(() =>
    expect(screen.getByRole('textbox', { name: '源码编辑器' })).toHaveValue(
      'int main(void) { return 0; }\n'
    )
  )
  await user.click(within(editor).getByRole('button', { name: '保存为修复提交' }))
  expect(await screen.findByText('已保存人工修复提交 bbbbbbbb')).toBeInTheDocument()
  expect(api.save).toHaveBeenCalledWith('run-1', base, [
    { path: 'lib/main.c', content: 'int main(void) { return 0; }\n' },
    { path: 'lib/util.c', content: 'int x;\n' }
  ])
  expect(within(editor).getByRole('link', { name: '下载人工补丁' })).toHaveAttribute(
    'href',
    `/api/ai-migrations/run-1/editor/commits/${commit}/patch?download=true`
  )
})

it('uses the review area for conclusions when there are no associated files', async () => {
  const result = JSON.stringify({
    ...JSON.parse(sampleResult),
    expectedCount: 1,
    missingCount: 0,
    entries: [
      { id: 'rule-1', status: 'NO_WORK_NEEDED', files: [], reason: 'NO_WORK_NEEDED: 属于通用测试' }
    ]
  })
  api.artifact.mockImplementation(async (_, kind) => ({
    kind,
    content: kind === 'diff' ? '' : result,
    truncated: false
  }))
  render('?view=review')
  const review = within(await screen.findByRole('region', { name: '文件审阅' }))
  expect(await review.findByText('属于通用测试')).toBeVisible()
  expect(review.getByText('逐条结论', { exact: true })).toBeVisible()
  expect(review.queryByRole('button', { name: '代码差异' })).not.toBeInTheDocument()
  const directory = within(screen.getByRole('complementary', { name: '文件列表' }))
  expect(directory.getByText('未关联文件的结论（1）').closest('button')).toHaveAttribute(
    'aria-current',
    'true'
  )
})

it('retains the Web IDE draft when the server rejects a stale revision', async () => {
  const user = userEvent.setup()
  const base = 'a'.repeat(40)
  const latest = 'c'.repeat(40)
  api.run.mockResolvedValue({
    ...completed(),
    artifacts: [...artifacts, { id: 'source', artifactType: 'MIGRATION_SOURCE_V1' }]
  })
  api.editor.mockResolvedValue({ head: base, aiCommit: base, files: ['main.c'] })
  api.file.mockResolvedValue('int a;\n')
  api.save.mockRejectedValue({
    isAxiosError: true,
    response: {
      data: {
        code: 'AI_MIGRATION_EDITOR_CONFLICT',
        details: { currentCommit: latest }
      }
    }
  })
  render('?view=editor')
  const source = await screen.findByRole('textbox', { name: '源码编辑器' })
  fireEvent.change(source, { target: { value: 'int draft;\n' } })
  await user.click(screen.getByRole('button', { name: '保存为修复提交' }))
  expect(await screen.findByRole('button', { name: '比对最新版本' })).toBeInTheDocument()
  expect(source).toHaveValue('int draft;\n')
})
