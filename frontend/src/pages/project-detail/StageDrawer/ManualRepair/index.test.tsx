import { MemoryRouter, useLocation } from 'react-router'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { confirmationDetail, confirmedFix } from '@/test/assessment-confirmation-fixtures'
import { createAssessmentLatest } from '@/test/assessment-review-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'

import { migrationReviewHistoryState } from '../../projectView'
import ManualRepair from '.'
import ConfirmedRepairEntry from './ConfirmedRepairEntry'
const api = vi.hoisted(() => ({ getAssessmentLatest: vi.fn(), getAssessmentConfirmation: vi.fn() }))
vi.mock('@/api/project/assessment-review', () => api)
vi.mock('@/components/BaseDrawer', () => ({
  default: ({
    children,
    extra,
    title
  }: {
    children: React.ReactNode
    extra?: React.ReactNode
    title: React.ReactNode
  }) => (
    <div>
      {title}
      {extra}
      {children}
    </div>
  )
}))
vi.mock('../../MigrationRun', () => ({ default: () => <div>文件审阅</div> }))
beforeEach(() => {
  vi.clearAllMocks()
  localStorage.clear()
  api.getAssessmentLatest.mockResolvedValue(createAssessmentLatest())
  api.getAssessmentConfirmation.mockResolvedValue(confirmationDetail())
})
function render() {
  const onStageChange = vi.fn()
  return {
    onStageChange,
    ...renderWithQueryClient(
      <ConfirmedRepairEntry
        projectId="project-1"
        visible
        onClose={vi.fn()}
        onStageChange={onStageChange}
      />
    )
  }
}

it('returns a result opened from run history to the migration entry', async () => {
  function Location() {
    return <output>{useLocation().pathname}</output>
  }
  renderWithQueryClient(
    <MemoryRouter
      initialEntries={[
        {
          pathname: '/projects/project-1/workflow/manual/runs/run-1',
          search: '?view=review',
          state: migrationReviewHistoryState
        }
      ]}
    >
      <ManualRepair projectId="project-1" migrationRunId="run-1" visible onClose={vi.fn()} />
      <Location />
    </MemoryRouter>
  )
  expect(await screen.findByText('文件审阅')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: '返回运行历史' }))
  expect(screen.getByText('/projects/project-1/workflow/manual', { exact: true })).toBeVisible()
})
describe('real repair entry', () => {
  it('opens source management to submit and activate a repaired version', async () => {
    const { onStageChange } = render()

    expect(
      await screen.findByText('修复后，请在源码管理提交新版本并确认分析基线，再基于新基线扫描。')
    ).toBeVisible()
    expect(screen.queryByRole('button', { name: '前往扫描' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '重新提交源码' }))
    expect(onStageChange).toHaveBeenCalledExactlyOnceWith('assets')
  })

  it('ignores local confirmation flags and redirects an unconfirmed draft', async () => {
    localStorage.setItem('rvport:assessment-workspace-confirmed:project-1', 'true')
    const { onStageChange } = render()
    expect(await screen.findByText('请先确认当前版本的待修复清单。')).toBeInTheDocument()
    expect(api.getAssessmentConfirmation).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: '前往结果评估' }))
    expect(onStageChange).toHaveBeenCalledWith('report')
  })
  it('does not consume a confirmed empty list', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({
        freshness: 'CURRENT',
        currentFixList: confirmedFix({ itemCount: 0, reasonCode: 'CONFIRMED_EMPTY' })
      })
    )
    render()
    expect(await screen.findByText('当前已确认无需修复。')).toBeInTheDocument()
    expect(api.getAssessmentConfirmation).not.toHaveBeenCalled()
  })
  it('reads only the current nonempty confirmation and exposes no repair execution', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({ freshness: 'CURRENT', currentFixList: confirmedFix() })
    )
    render()
    expect(await screen.findByText('当前有效清单 · 待修复 1 项')).toBeInTheDocument()
    expect(screen.queryByText(/独立的知识库扫描输入/)).not.toBeInTheDocument()
    expect(api.getAssessmentConfirmation).toHaveBeenCalledWith('report-1', 'confirmation-1', {
      page: 1,
      pageSize: 20,
      scope: 'TO_FIX'
    })
    expect(screen.queryByRole('button', { name: /开始修复|生成补丁/ })).not.toBeInTheDocument()
    expect(screen.getByText('确认时证据')).toBeInTheDocument()
  })
  it('fails closed for a stale snapshot or a version mismatch', async () => {
    api.getAssessmentLatest.mockResolvedValue(
      createAssessmentLatest({ freshness: 'CURRENT', currentFixList: confirmedFix() })
    )
    api.getAssessmentConfirmation.mockResolvedValue(
      confirmationDetail({ availableForCurrentWorkflow: false })
    )
    render()
    expect(await screen.findByText('该确认清单已失效，请重新核对当前版本。')).toBeInTheDocument()
    expect(screen.queryByText('确认时证据')).not.toBeInTheDocument()
  })
  it('offers retry when qualification fails', async () => {
    api.getAssessmentLatest
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValue(createAssessmentLatest())
    render()
    await userEvent.click(await screen.findByRole('button', { name: '重新读取清单' }))
    await waitFor(() => expect(api.getAssessmentLatest).toHaveBeenCalledTimes(2))
  })
})
