import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ConfigProvider } from 'antd'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  createAssessmentLatest,
  createAssessmentReadiness,
  createAssessmentRun
} from '@/test/assessment-review-fixtures'
import { createEvaluationReport, createReportTask } from '@/test/evaluation-report-fixtures'
import { createAgentRuntime, createModelProfile } from '@/test/model-profile-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'

import { assessmentReviewQueryKeys as keys } from '../../../assessmentReviewQueryKeys'
import AssessmentWorkspace from './AssessmentWorkspace'

const api = vi.hoisted(() => ({
  getModelStageAssignments: vi.fn(),
  getAssessmentReadiness: vi.fn(),
  getAssessmentLatest: vi.fn(),
  getAssessmentInputPreview: vi.fn(),
  generateAssessment: vi.fn(),
  getProjectTask: vi.fn(),
  getProjectEvaluationReport: vi.fn()
}))
vi.mock('@/api/admin/models', () => ({ getModelStageAssignments: api.getModelStageAssignments }))
vi.mock('@/api/project/assessment-review', () => api)
vi.mock('@/api/project/build-validation', () => ({ getProjectTask: api.getProjectTask }))
vi.mock('@/api/project/assessment-report', () => ({
  getProjectEvaluationReport: api.getProjectEvaluationReport,
  getProjectEvaluationReportDownloadUrl: (id: string, format: string) =>
    `/api/reports/${id}/download?format=${format}`
}))

vi.mock('./AssessmentReviewBrowser', () => ({
  default: ({ readOnly, reportId }: { readOnly?: boolean; reportId: string }) => (
    <div aria-label="报告问题浏览" data-report-id={reportId} data-read-only={readOnly} />
  )
}))

const props = { projectId: 'p', live: true, onConfirmedChange: vi.fn(), onFooterChange: vi.fn() }
const render = () => renderWithQueryClient(<AssessmentWorkspace {...props} />)
beforeEach(() => {
  vi.clearAllMocks()
  api.getModelStageAssignments.mockResolvedValue([])
  window.localStorage.clear()
  api.getAssessmentReadiness.mockResolvedValue(createAssessmentReadiness())
  api.getAssessmentLatest.mockResolvedValue(createAssessmentLatest())
  api.getAssessmentInputPreview.mockResolvedValue({
    items: [],
    total: 0,
    page: 1,
    pageSize: 5,
    hasMore: false
  })
  api.generateAssessment.mockResolvedValue({
    ...createReportTask(),
    id: 'task-1',
    reportId: 'report-1'
  })
  api.getProjectTask.mockResolvedValue({ ...createReportTask(), id: 'task-1', status: 'RUNNING' })
  api.getProjectEvaluationReport.mockResolvedValue(
    createEvaluationReport({
      id: 'report-1',
      review: {
        ...createAssessmentRun(),
        writable: true,
        draftSummary: {
          version: 0,
          total: 0,
          toFixCount: 0,
          pendingReviewCount: 0,
          excludedCount: 0,
          manualCount: 0
        }
      }
    })
  )
})

describe('existing assessment workspace with server generation', () => {
  it('ignores local generated flags and renders actual zero-candidate eligibility', async () => {
    window.localStorage.setItem('rvport:assessment-workspace-generated:p', 'true')
    render()
    const generate = await screen.findByRole('button', { name: '生成评估报告' })
    await waitFor(() => expect(generate).toBeEnabled())
    expect(screen.getByText('已完成 · 0 项候选')).toBeInTheDocument()
    expect(screen.queryByText('已完成 · 6 项发现')).not.toBeInTheDocument()
    await userEvent.click(generate)
    expect(await screen.findByText('正在生成评估报告')).toBeInTheDocument()
    expect(api.generateAssessment.mock.calls[0][1].mode).toBe('STANDARD')
    expect(props.onConfirmedChange).toHaveBeenCalledWith(false)
  })

  it('explains unavailable analysis and keeps zero candidates distinct from missing prerequisites', async () => {
    const ready = createAssessmentReadiness()
    api.getAssessmentReadiness.mockResolvedValue(
      createAssessmentReadiness({
        canGenerate: false,
        canGenerateStandard: false,
        sources: ready.sources.map((source) => ({ ...source, available: false, runId: null }))
      })
    )
    const { queryClient } = render()
    expect(await screen.findByText('等待分析结果')).toBeInTheDocument()
    expect(screen.getByText('完成任一项分析后即可生成。')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '生成评估报告' })).toBeDisabled()
    expect(screen.queryByText(/本次候选共 0 项/)).not.toBeInTheDocument()
    api.getAssessmentReadiness.mockResolvedValue(ready)
    await act(() => queryClient.invalidateQueries({ queryKey: keys.project('p') }))
    await waitFor(() => expect(screen.getByRole('button', { name: '生成评估报告' })).toBeEnabled())
    expect(screen.getByText('分析结果已就绪')).toBeInTheDocument()
    expect(screen.getByText('本次候选共 0 项，可生成当前版本报告。')).toBeInTheDocument()
  })

  it.each([false, true])('omits AI migration from analysis readiness (%s)', async (available) => {
    const [scan] = createAssessmentReadiness().sources
    api.getAssessmentReadiness.mockResolvedValue(
      createAssessmentReadiness({
        sources: [
          { ...scan, candidateCount: 64 },
          { ...scan, type: 'DEPENDENCY_RESULT', available: false, runId: null },
          { ...scan, type: 'FLOATING_POINT_FINDING', available: false, runId: null },
          { ...scan, type: 'MEMORY_ORDER_FINDING', available: false, runId: null },
          { ...scan, type: 'AI_MIGRATION_RESULT', available, runId: available ? 'migration' : null }
        ]
      })
    )
    render()
    const analysis = within(await screen.findByRole('region', { name: '本次可用的分析结果' }))
    expect(analysis.getByText('1 / 4 项就绪')).toBeVisible()
    expect(analysis.getAllByRole('listitem')).toHaveLength(4)
    expect(analysis.queryByText('AI 迁移结果')).not.toBeInTheDocument()
    expect(analysis.getByText('已完成 · 64 项候选')).toBeVisible()
    expect(screen.getByRole('button', { name: '生成评估报告' })).toBeEnabled()
  })

  it('blocks AI using personal readiness and links to the real personal binding', async () => {
    render()
    await screen.findByRole('button', { name: '生成评估报告' })
    await userEvent.click(screen.getByRole('radio', { name: 'AI 增强报告' }))
    expect(screen.getByText('请配置个人报告复核模型')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '生成评估报告' })).toBeDisabled()
    expect(screen.getByRole('link', { name: '立即配置' })).toHaveAttribute(
      'href',
      '/settings/models#REPORT_AI_REVIEW-title'
    )
  })

  it('shows the bound model and Agent with an edit link', async () => {
    api.getAssessmentReadiness.mockResolvedValue(
      createAssessmentReadiness({
        canGenerateAi: true,
        recommendedMode: 'AI_ENHANCED',
        aiBlockers: []
      })
    )
    api.getModelStageAssignments.mockResolvedValue([
      {
        stage: 'REPORT_AI_REVIEW',
        modelProfileId: 'profile-1',
        agentRuntimeId: 'runtime-1',
        modelProfile: createModelProfile({ name: '评估模型', model: 'review-model' }),
        agentRuntime: createAgentRuntime({ name: '评估 Agent' })
      }
    ])
    render()
    expect(await screen.findByText('模型：评估模型（review-model）')).toBeInTheDocument()
    expect(screen.getByText('Agent：评估 Agent')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '修改配置' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '立即配置' })).not.toBeInTheDocument()
  })

  it('keeps a successful report and downloads visible after a later failed generation', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        currentReport: createAssessmentRun(),
        latestGeneration: createAssessmentRun({ taskId: 'failed', status: 'FAILED' })
      })
    )
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'failed',
      status: 'FAILED',
      errorMessage: '模型服务不可用'
    })
    render()
    expect(await screen.findByRole('heading', { name: '报告与问题清单' })).toBeInTheDocument()
    expect(await screen.findByText('模型服务不可用')).toBeInTheDocument()
    const download = await screen.findByRole('link', { name: '下载 JSON' })
    expect(download).toHaveAttribute('href', '/api/reports/report-1/download?format=JSON')
    expect(screen.getByLabelText('报告操作')).toContainElement(download)
    expect(screen.getByLabelText('报告操作')).toContainElement(
      screen.getByRole('link', { name: '下载 HTML' })
    )
    expect(screen.getByLabelText('报告问题浏览')).toHaveAttribute('data-read-only', 'false')
    await userEvent.click(
      within(screen.getByLabelText('报告操作')).getByRole('button', { name: '重新生成报告' })
    )
    expect(await screen.findByRole('dialog', { name: '重新生成评估报告' })).toBeInTheDocument()
    expect(screen.queryByText('报告 #R-2026-1112')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '确认无需修复' })).not.toBeInTheDocument()
    expect(screen.queryByText('clang')).not.toBeInTheDocument()
  })

  it('opens regeneration from migration without submitting a report automatically', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({ currentReport: createAssessmentRun() })
    )
    renderWithQueryClient(
      <ConfigProvider theme={{ token: { motion: false } }}>
        <AssessmentWorkspace {...props} regenerateOnOpen />
      </ConfigProvider>
    )
    await waitFor(() =>
      expect(screen.getByRole('dialog', { name: '重新生成评估报告' })).toBeVisible()
    )
    expect(api.generateAssessment).not.toHaveBeenCalled()
  })

  it('keeps the previous report read-only through regeneration and until the new report arrives', async () => {
    const task = {
      ...createReportTask(),
      id: 'new-task',
      status: 'RUNNING',
      message: '读取分析输入'
    }
    const currentReport = createAssessmentRun()
    const latestGeneration = createAssessmentRun({
      reportId: 'report-2',
      taskId: task.id,
      status: 'RUNNING',
      generationSequence: 2
    })
    api.getProjectTask.mockResolvedValue(task)
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({ freshness: 'CURRENT', currentReport, latestGeneration })
    )
    api.getProjectEvaluationReport.mockImplementation(async (id: string) =>
      createEvaluationReport({ id })
    )
    const { queryClient } = render()
    expect(await screen.findByText('正在重新生成评估报告')).toBeVisible()
    expect(await screen.findByText('读取分析输入')).toBeVisible()
    const header = within(screen.getByLabelText('报告操作'))
    expect(header.getByRole('heading', { name: '上一份报告' })).toBeVisible()
    expect(header.getByText('#report-1')).toBeVisible()
    expect(header.getByText('只读')).toBeVisible()
    expect(header.queryByText('普通报告已生成')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '重新生成报告' })).not.toBeInTheDocument()
    expect(await screen.findByLabelText('报告问题浏览')).toHaveAttribute('data-read-only', 'true')
    expect(header.getByRole('link', { name: '下载 JSON' })).toHaveAttribute(
      'href',
      '/api/reports/report-1/download?format=JSON'
    )

    act(() => queryClient.setQueryData(keys.task(task.id), { ...task, status: 'SUCCEEDED' }))
    expect(await screen.findByText('正在载入新报告')).toBeVisible()
    expect(screen.getByLabelText('报告问题浏览')).toHaveAttribute('data-read-only', 'true')

    const newReport = { ...latestGeneration, status: 'SUCCEEDED' as const }
    const latest = createAssessmentLatest({
      freshness: 'CURRENT',
      currentReport: newReport,
      latestGeneration: newReport
    })
    api.getAssessmentLatest.mockResolvedValue(latest)
    act(() => queryClient.setQueryData(keys.latest('p'), latest))
    expect(await screen.findByRole('heading', { name: '报告与问题清单' })).toBeVisible()
    const browser = await screen.findByLabelText('报告问题浏览')
    expect(browser).toHaveAttribute('data-report-id', 'report-2')
    expect(browser).toHaveAttribute('data-read-only', 'false')
    expect(screen.queryByText('正在载入新报告')).not.toBeInTheDocument()
    expect(header.getByRole('link', { name: '下载 JSON' })).toHaveAttribute(
      'href',
      '/api/reports/report-2/download?format=JSON'
    )
  })

  it('explains an unavailable AI runtime and keeps standard generation available', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({ latestGeneration: createAssessmentRun({ status: 'FAILED' }) })
    )
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'task-1',
      status: 'FAILED',
      errorMessage: 'REPORT_AI_SANDBOX_UNAVAILABLE'
    })
    render()
    expect(
      await screen.findByText(
        '当前运行环境无法执行 AI 复核，可选择普通报告，或联系管理员检查运行环境。'
      )
    ).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: '生成评估报告' })).toBeEnabled())
    expect(screen.queryByText('REPORT_AI_SANDBOX_UNAVAILABLE')).not.toBeInTheDocument()
  })

  it.each(['REPORT_AI_REVIEW_INPUT_TOO_LARGE', '   '])(
    'shows the input limit and keeps generation as the only footer action (%j)',
    async (errorMessage) => {
      api.getAssessmentLatest.mockResolvedValue(
        createAssessmentLatest({ latestGeneration: createAssessmentRun({ status: 'FAILED' }) })
      )
      api.getProjectTask.mockResolvedValue({
        ...createReportTask(),
        id: 'task-1',
        status: 'FAILED',
        errorCode: 'TASK_HANDLER_FAILED',
        errorMessage,
        message: 'REPORT_AI_REVIEW_INPUT_TOO_LARGE'
      })
      render()
      const failure = within(await screen.findByRole('alert'))
      expect(failure.getByText('最近一次报告生成未成功')).toBeInTheDocument()
      expect(failure.queryByRole('button')).not.toBeInTheDocument()
      expect(
        await failure.findByText(
          'AI 复核输入超出处理上限。可切换到普通报告，或联系管理员检查 AI 复核输入限制。'
        )
      ).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: /刷新生成/ })).not.toBeInTheDocument()
      expect(screen.queryByText('REPORT_AI_REVIEW_INPUT_TOO_LARGE')).not.toBeInTheDocument()
      const generate = screen.getByRole('button', { name: '生成评估报告' })
      expect(generate).toBeEnabled()
      expect(api.generateAssessment).not.toHaveBeenCalled()
    }
  )

  it('explains a timeout while preserving the previous successful report', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        currentReport: createAssessmentRun(),
        latestGeneration: createAssessmentRun({ taskId: 'timeout-task', status: 'FAILED' })
      })
    )
    api.getProjectTask.mockResolvedValue({
      ...createReportTask(),
      id: 'timeout-task',
      status: 'FAILED',
      errorMessage: 'REPORT_AI_TIMEOUT'
    })
    render()
    expect(
      await screen.findByText('AI 复核超时，请检查模型连接后重试，或选择普通报告。')
    ).toBeInTheDocument()
    expect(screen.getByText('上一份成功报告仍可查看和下载。')).toBeInTheDocument()
    expect(screen.queryByText('REPORT_AI_TIMEOUT')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: '下载 JSON' })).toHaveAttribute(
      'href',
      '/api/reports/report-1/download?format=JSON'
    )
  })

  it('shows a recoverable error for malformed readiness instead of mapping undefined', async () => {
    api.getAssessmentReadiness.mockResolvedValue({ canGenerateStandard: true })
    render()
    expect(await screen.findByText('报告生成条件读取失败，请重新加载。')).toBeInTheDocument()
    api.getAssessmentReadiness.mockResolvedValue(createAssessmentReadiness())
    await userEvent.click(screen.getByRole('button', { name: '重新加载' }))
    expect(await screen.findByRole('button', { name: '生成评估报告' })).toBeInTheDocument()
  })
})
