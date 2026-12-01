import { MemoryRouter } from 'react-router'
import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError } from 'axios'
import { beforeEach, expect, it, vi } from 'vitest'

import { createAgentRuntime, createModelProfile } from '@/test/model-profile-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'
import type { ProjectOverview } from '@/types/project'

import { makeMigrationRun } from '../../MigrationRun/testFixtures'
import { ProjectOverviewContext } from '../../ProjectOverviewContext'
import { projectQueryKeys } from '../../queryKeys'
import AiMigration from '.'

const api = vi.hoisted(() => ({
  assignments: vi.fn(),
  scans: vi.fn(),
  report: vi.fn(),
  readiness: vi.fn(),
  create: vi.fn(),
  runs: vi.fn()
}))
vi.mock('@/api/admin/models', () => ({ getModelStageAssignments: api.assignments }))
vi.mock('@/api/project/knowledge-base', () => ({ getProjectKnowledgeBaseScans: api.scans }))
vi.mock('@/api/project/assessment-review', () => ({
  getAssessmentLatest: api.report
}))
vi.mock('@/api/project/workflow', () => ({ getProjectStageReadiness: api.readiness }))
vi.mock('@/api/project/ai-migration', () => ({
  createProjectAiMigration: api.create,
  getProjectAiMigrations: api.runs
}))

const sourceId = 'source-1'
const projectId = 'project-1'

function migrationReadiness(reasonCode: string, selectedCount: number, projectableCount: number) {
  return {
    prerequisites: [
      {
        key: 'REPORT',
        status: projectableCount > 0 ? 'SATISFIED' : 'MISSING',
        referenceId: 'report-1',
        reasonCode,
        details: { selectedCount, projectableCount, blockedCount: selectedCount - projectableCount }
      }
    ]
  }
}

function render(visible = true) {
  const onOpenRun = vi.fn()
  const refetch = vi.fn()
  const view = (open: boolean) => (
    <MemoryRouter>
      <ProjectOverviewContext.Provider
        value={{
          projectId,
          data: { currentContext: { activeSourceRevision: { id: sourceId } } } as ProjectOverview,
          isLoading: false,
          isFetching: false,
          isError: false,
          refetch
        }}
      >
        <AiMigration projectId={projectId} visible={open} onOpenRun={onOpenRun} />
      </ProjectOverviewContext.Provider>
    </MemoryRouter>
  )
  const page = renderWithQueryClient(view(visible))
  return {
    ...page,
    onOpenRun,
    show: (open: boolean) => page.rerender(view(open))
  }
}

beforeEach(() => {
  vi.resetAllMocks()
  api.assignments.mockResolvedValue([
    {
      stage: 'AI_MIGRATION',
      modelProfile: createModelProfile({ wireApi: 'CHAT' }),
      agentRuntime: createAgentRuntime()
    }
  ])
  api.report.mockResolvedValue({
    currentReport: { reportId: 'report-1', sourceRevisionId: sourceId }
  })
  api.readiness.mockResolvedValue(migrationReadiness('REPORT_READY', 3, 2))
  api.runs.mockResolvedValue({ items: [], total: 0, page: 0, pageSize: 20 })
})

it('loads one shared first page only when the repair panel is visible', async () => {
  api.runs.mockResolvedValue({ items: [makeMigrationRun()], total: 1, page: 0, pageSize: 20 })
  const page = render(false)
  const refresh = () =>
    act(() =>
      page.queryClient.invalidateQueries({ queryKey: projectQueryKeys.aiMigrations(projectId) })
    )

  await refresh()
  expect(api.runs).not.toHaveBeenCalled()
  page.show(true)
  expect(await screen.findByRole('button', { name: '查看进度' })).toBeInTheDocument()
  expect(api.runs).toHaveBeenCalledTimes(1)
  await refresh()
  expect(api.runs).toHaveBeenCalledTimes(2)

  page.show(false)
  await refresh()
  expect(api.runs).toHaveBeenCalledTimes(2)
})

it('distinguishes an unreadable model binding from history failure and retries only the history', async () => {
  api.assignments.mockRejectedValue(new Error('model service unavailable'))
  api.runs
    .mockRejectedValueOnce(new Error('migration history unavailable'))
    .mockResolvedValue({ items: [], total: 0, page: 0, pageSize: 20 })
  render()

  const bindings = screen.getByRole('region', { name: '执行配置' })
  expect(await within(bindings).findAllByText('读取失败')).toHaveLength(2)
  expect(within(bindings).queryByText('未绑定')).not.toBeInTheDocument()
  expect(await screen.findByText('无法读取迁移模型和 Agent 配置，请刷新后重试。')).toBeVisible()
  expect(screen.getByRole('button', { name: '发起迁移' })).toBeDisabled()

  const history = screen.getByRole('region', { name: '迁移运行历史' })
  expect(await within(history).findByText('迁移运行记录读取失败。')).toBeVisible()
  await userEvent.click(within(history).getByRole('button', { name: /^重\s*试$/ }))
  expect(await within(history).findByText('还没有发起过 AI 迁移')).toBeVisible()
  expect(api.runs).toHaveBeenCalledTimes(2)
  expect(api.assignments).toHaveBeenCalledTimes(1)
  expect(api.assignments).toHaveBeenCalledWith(
    expect.objectContaining({ suppressErrorToast: true })
  )
})

it('does not poll the list while a migration is running', async () => {
  vi.useFakeTimers()
  api.runs.mockResolvedValue({ items: [makeMigrationRun()], total: 1, page: 0, pageSize: 20 })
  const page = render()
  try {
    await act(() => vi.advanceTimersByTimeAsync(1))
    expect(screen.getByRole('button', { name: '查看进度' })).toBeInTheDocument()
    await act(() => vi.advanceTimersByTimeAsync(30_000))
    expect(api.runs).toHaveBeenCalledTimes(1)
  } finally {
    page.unmount()
    page.queryClient.clear()
    vi.useRealTimers()
  }
})

it('keeps the most recent result for this source available without blocking a new migration', async () => {
  api.runs.mockResolvedValue({
    items: [
      makeMigrationRun({ id: 'other', sourceRevisionId: 'old' }),
      makeMigrationRun({ id: 'completed', status: 'SUCCEEDED', scanRunId: null })
    ],
    total: 2,
    page: 0,
    pageSize: 20
  })
  render()
  const summary = await screen.findByText('当前源码最近运行')
  const history = screen.getByRole('region', { name: '迁移运行历史' })
  expect(within(history).queryByText(/scan-1|关联扫描/)).not.toBeInTheDocument()
  expect(screen.getAllByRole('link', { name: '查看结果' })).toHaveLength(1)
  expect(within(summary.closest('li')!).getByRole('link', { name: '查看结果' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/manual/runs/completed?view=review'
  )
  expect(screen.getByRole('button', { name: '发起迁移' })).toBeEnabled()
})

it('opens the run from the task resource and locks repeated submissions', async () => {
  let resolve!: (value: unknown) => void
  api.create.mockReturnValue(
    new Promise((complete) => {
      resolve = complete
    })
  )
  const { onOpenRun } = render()
  const start = screen.getByRole('button', { name: '发起迁移' })
  await waitFor(() => expect(start).toBeEnabled())
  await userEvent.dblClick(start)
  expect(api.create).toHaveBeenCalledExactlyOnceWith(projectId)
  resolve({ id: 'task-1', projectId, resource: { type: 'ai_migration_run', id: 'run-1' } })
  await waitFor(() => expect(onOpenRun).toHaveBeenCalledExactlyOnceWith('run-1'))
})

it('recovers a created run by task ID when the resource is missing', async () => {
  api.create.mockImplementation(async () => {
    api.runs.mockResolvedValue({ items: [makeMigrationRun()], total: 1, page: 0, pageSize: 20 })
    return { id: 'task-1', projectId, resource: {} }
  })
  const { onOpenRun } = render()
  const start = screen.getByRole('button', { name: '发起迁移' })
  await waitFor(() => expect(start).toBeEnabled())
  await userEvent.click(start)
  await waitFor(() => expect(onOpenRun).toHaveBeenCalledWith('run-1'))
})

it('checks an active run past other versions and retains older results in the history', async () => {
  const failed = makeMigrationRun({ id: 'failed', status: 'FAILED' })
  const success = makeMigrationRun({ id: 'success', status: 'SUCCEEDED' })
  api.runs.mockImplementation(async (_, page) =>
    page === 0
      ? { items: [failed, success], total: 21, page, pageSize: 20 }
      : { items: [makeMigrationRun()], total: 21, page, pageSize: 20 }
  )
  const { onOpenRun } = render()
  await userEvent.click(await screen.findByRole('button', { name: '查看进度' }))
  expect(onOpenRun).toHaveBeenCalledWith('run-1')
  expect(screen.getByRole('link', { name: '查看结果' })).toHaveAttribute(
    'href',
    '/projects/project-1/workflow/manual/runs/success?view=review'
  )
})

it('opens and refreshes without querying KB scans and explains service-side lack of projectable entries', async () => {
  api.create.mockRejectedValue(
    Object.assign(new AxiosError(), {
      response: { status: 400, data: { error: { code: 'AI_MIGRATION_NO_ENTRIES' } } }
    })
  )
  render()
  const start = screen.getByRole('button', { name: '发起迁移' })
  await waitFor(() => expect(start).toBeEnabled())
  expect(screen.queryByText('知识库扫描')).not.toBeInTheDocument()
  expect(api.scans).not.toHaveBeenCalled()
  await userEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }))
  await waitFor(() => expect(api.report).toHaveBeenCalledTimes(2))
  await waitFor(() => expect(start).toBeEnabled())
  expect(api.scans).not.toHaveBeenCalled()
  await userEvent.click(start)
  expect(
    await screen.findByText('当前评估报告的待修复条目中没有可提交的迁移项。')
  ).toBeInTheDocument()
})

it('requires a current report and does not require a confirmed fix list', async () => {
  api.report.mockResolvedValueOnce({ currentReport: null })
  render()
  expect(await screen.findByText('请先生成当前源码的评估报告。')).toBeVisible()
  expect(screen.getByRole('button', { name: '发起迁移' })).toBeDisabled()
  await userEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }))
  await waitFor(() => expect(screen.getByRole('button', { name: '发起迁移' })).toBeEnabled())
  expect(screen.getByText('report-1')).toBeVisible()
})

it.each([
  ['AI_MIGRATION_REPORT_STALE', 3, '评估报告已过期，请重新生成后发起迁移。'],
  ['AI_MIGRATION_NO_ENTRIES', 0, '当前评估报告的待修复条目中没有可提交的迁移项。']
] as const)('rejects unavailable report input %#', async (reasonCode, selectedCount, message) => {
  api.readiness.mockResolvedValue(migrationReadiness(reasonCode, selectedCount, 0))
  render()
  expect(await screen.findByText(message)).toBeVisible()
  expect(screen.getByRole('button', { name: '发起迁移' })).toBeDisabled()
  expect(api.create).not.toHaveBeenCalled()
})

it('starts from report fix items without a confirmed list after readiness allows it', async () => {
  api.report.mockResolvedValue({
    currentReport: { reportId: 'report-1', sourceRevisionId: sourceId, draftVersion: 1 },
    currentFixList: { available: false }
  })
  api.readiness.mockResolvedValueOnce(migrationReadiness('AI_MIGRATION_NO_ENTRIES', 8, 0))
  api.create.mockResolvedValue({
    id: 'task-1',
    projectId,
    resource: { type: 'ai_migration_run', id: 'run-1' }
  })
  render()
  expect(await screen.findByText(/待修复 8 条，可提交 0 条，暂不可提交 8 条/)).toBeVisible()
  expect(screen.getByText(/人工补充或无法定位到源码的条目会被跳过/)).toBeVisible()
  const start = screen.getByRole('button', { name: '发起迁移' })
  expect(start).toBeDisabled()
  expect(api.create).not.toHaveBeenCalled()
  expect(api.readiness).toHaveBeenCalledWith(projectId, 'ai-migration')
  await userEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }))
  await waitFor(() => expect(start).toBeEnabled())
  await userEvent.click(start)
  expect(api.create).toHaveBeenCalledExactlyOnceWith(projectId)
})

it('links to account model configuration when the chosen protocol differs', async () => {
  api.assignments.mockResolvedValue([
    {
      stage: 'AI_MIGRATION',
      modelProfile: createModelProfile({ wireApi: 'RESPONSES' }),
      agentRuntime: createAgentRuntime()
    }
  ])
  render()
  expect(await screen.findByRole('link', { name: '前往模型配置' })).toHaveAttribute(
    'href',
    '/settings/models'
  )
  expect(screen.getByRole('button', { name: '发起迁移' })).toBeDisabled()
})
