import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'

import { renderWithQueryClient } from '@/test/test-utils'
import type { AiMigrationVerification } from '@/types/project/ai-migration'

import { makeMigrationRun, RUN_TIME } from '../testFixtures'
import VerificationPanel from './VerificationPanel'

const api = vi.hoisted(() => ({
  create: vi.fn(),
  list: vi.fn(),
  downloadUrl: vi.fn(
    (verifyRunId: string, kind: string) =>
      `/api/ai-migrations/verifications/${verifyRunId}/artifacts/${kind}/download`
  )
}))
vi.mock('@/api/project/ai-migration', () => ({
  createMigrationVerification: api.create,
  getMigrationVerifications: api.list,
  getMigrationVerificationArtifactDownloadUrl: api.downloadUrl
}))
vi.mock('../../StageDrawer/components/TaskLogPanel', () => ({
  TaskLogPanel: ({ taskId, status }: { taskId: string; status: string }) => (
    <section aria-label="AI 构建验证日志">日志 {taskId} {status}</section>
  )
}))

function makeVerification(
  overrides: Partial<AiMigrationVerification> = {}
): AiMigrationVerification {
  return {
    id: 'verify-1',
    projectId: 'project-1',
    taskId: 'verify-task-1',
    migrationRunId: 'run-1',
    status: 'SUCCEEDED',
    summary: {
      verifyStatus: 'PASS',
      verifyPartial: false,
      finalLine: 'DONE',
      targetCount: 4,
      passedCases: 10,
      failedCases: 0,
      skippedCases: 0
    },
    createdAt: RUN_TIME,
    startedAt: RUN_TIME,
    finishedAt: RUN_TIME,
    artifacts: [
      {
        id: 'artifact-1',
        artifactType: 'VERIFY_RESULT_V1',
        contentType: 'application/json',
        sizeBytes: 128,
        summary: { artifactVersion: 1 },
        createdAt: RUN_TIME
      },
      {
        id: 'artifact-2',
        artifactType: 'VERIFY_REPORT_V1',
        contentType: 'application/gzip',
        sizeBytes: 4096,
        summary: { artifactVersion: 1 },
        createdAt: RUN_TIME
      }
    ],
    ...overrides
  }
}

beforeEach(() => {
  vi.resetAllMocks()
  api.list.mockResolvedValue([])
  api.create.mockResolvedValue({ id: 'verify-task-1', status: 'PENDING' })
})

function render(runStatus: 'SUCCEEDED' | 'RUNNING' = 'SUCCEEDED') {
  return renderWithQueryClient(
    <VerificationPanel projectId="project-1" migrationRun={makeMigrationRun({ status: runStatus })} />
  )
}

it('launches a verification from a succeeded run without an active one', async () => {
  render()
  const launch = await screen.findByRole('button', { name: '发起 AI 构建验证' })
  api.list.mockResolvedValue([
    makeVerification({ status: 'RUNNING', summary: null, finishedAt: null })
  ])
  await userEvent.click(launch)
  await waitFor(() => expect(api.create).toHaveBeenCalledExactlyOnceWith('project-1', 'run-1'))
  expect(await screen.findByText('验证进行中')).toBeInTheDocument()
})

it('does not offer launching while the migration run is still active', () => {
  render('RUNNING')
  expect(screen.queryByRole('button', { name: '发起 AI 构建验证' })).not.toBeInTheDocument()
})

it('shows the live task log while a verification is running', async () => {
  api.list.mockResolvedValue([
    makeVerification({ status: 'RUNNING', summary: null, finishedAt: null })
  ])
  render()
  expect(await screen.findByText('验证进行中')).toBeInTheDocument()
  expect(await screen.findByRole('region', { name: 'AI 构建验证日志' })).toBeInTheDocument()
  expect(screen.getByText(/日志 verify-task-1 RUNNING/)).toBeInTheDocument()
})

it('renders a passing summary with artifact names', async () => {
  api.list.mockResolvedValue([makeVerification()])
  render()
  expect(await screen.findByText('验证通过')).toBeInTheDocument()
  expect(screen.getByText(/4 个目标/)).toBeInTheDocument()
  expect(screen.getByText(/通过 10/)).toBeInTheDocument()
  // 可下载产物（结论/报告集）渲染为指向验证下载端点的链接；扫描副本无链接
  const resultLink = screen.getByText('构建验证结论').closest('a')
  expect(resultLink).toHaveAttribute(
    'href',
    '/api/ai-migrations/verifications/verify-1/artifacts/verify_result/download'
  )
  const reportLink = screen.getByText('验证报告集').closest('a')
  expect(reportLink).toHaveAttribute(
    'href',
    '/api/ai-migrations/verifications/verify-1/artifacts/verify_report/download'
  )
})

it('appends the skipped count for partial results', async () => {
  api.list.mockResolvedValue([
    makeVerification({
      summary: {
        verifyStatus: 'PARTIAL',
        verifyPartial: true,
        finalLine: 'DONE',
        targetCount: 4,
        passedCases: 6,
        failedCases: 1,
        skippedCases: 3
      }
    })
  ])
  render()
  expect(await screen.findByText('部分通过')).toBeInTheDocument()
  expect(screen.getByText('（部分验证：3 个用例已跳过）')).toBeInTheDocument()
})

it('shows the failure reason when a verification fails', async () => {
  api.list.mockResolvedValue([
    makeVerification({
      status: 'FAILED',
      summary: { failureReason: 'AI_MIGRATION_VERIFY_TIMED_OUT', finalLine: null }
    })
  ])
  render()
  expect(await screen.findByText('验证失败')).toBeInTheDocument()
  expect(screen.getByText('AI_MIGRATION_VERIFY_TIMED_OUT')).toBeInTheDocument()
})

it('keeps showing a loading state instead of the empty text while the list refreshes', async () => {
  api.list.mockReturnValue(new Promise(() => {}))
  render()
  expect(await screen.findByText('正在读取 AI 构建验证记录')).toBeInTheDocument()
  expect(screen.queryByText('尚未发起 AI 构建验证')).not.toBeInTheDocument()
})
