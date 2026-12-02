import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { confirmationDetail } from '@/test/assessment-confirmation-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'

import ReportConfirmationHistory from './ReportConfirmationHistory'
const api = vi.hoisted(() => ({
  getAssessmentConfirmations: vi.fn(),
  getAssessmentConfirmation: vi.fn(),
  getAssessmentConfirmationDownloadUrl: (r: string, c: string, f: string) =>
    `/api/reports/${r}/download?format=${f}&confirmationId=${c}`
}))
vi.mock('@/api/project/assessment-review', () => api)
beforeEach(() => {
  vi.clearAllMocks()
  api.getAssessmentConfirmations.mockResolvedValue({
    items: [
      { id: 'old-confirmation', draftVersion: 3, itemCount: 1, confirmedAt: '2026-11-23T00:00:00Z' }
    ],
    total: 1,
    page: 1,
    pageSize: 20,
    hasMore: false
  })
  api.getAssessmentConfirmation.mockResolvedValue(
    confirmationDetail({
      id: 'old-confirmation',
      confirmationId: 'old-confirmation',
      availableForCurrentWorkflow: false
    })
  )
})
describe('report confirmation history', () => {
  it('loads the selected immutable snapshot and scopes downloads to its confirmation id', async () => {
    renderWithQueryClient(<ReportConfirmationHistory reportId="report-1" />)
    await userEvent.click(await screen.findByRole('button', { name: /草稿版本 3/ }))
    expect(await screen.findByText('确认时证据')).toBeInTheDocument()
    expect(api.getAssessmentConfirmation).toHaveBeenCalledWith('report-1', 'old-confirmation', {
      page: 1,
      pageSize: 20,
      scope: 'ALL'
    })
    expect(screen.getByRole('link', { name: '下载清单 JSON' })).toHaveAttribute(
      'href',
      '/api/reports/report-1/download?format=JSON&confirmationId=old-confirmation'
    )
    await userEvent.click(screen.getByRole('button', { name: '返回确认记录' }))
    expect(screen.queryByText('确认时证据')).not.toBeInTheDocument()
  })
  it('retries a failed snapshot independently of the record list', async () => {
    api.getAssessmentConfirmation
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValue(confirmationDetail())
    renderWithQueryClient(<ReportConfirmationHistory reportId="report-1" />)
    await userEvent.click(await screen.findByRole('button', { name: /草稿版本 3/ }))
    await userEvent.click(await screen.findByRole('button', { name: '重试确认快照' }))
    expect(await screen.findByText('确认时证据')).toBeInTheDocument()
    expect(api.getAssessmentConfirmations).toHaveBeenCalledTimes(1)
  })
  it('explains an unconfirmed report without making up an empty confirmation', async () => {
    api.getAssessmentConfirmations.mockResolvedValue({ items: [], total: 0 })
    renderWithQueryClient(<ReportConfirmationHistory reportId="report-1" />)
    expect(await screen.findByText('暂无确认记录，草稿尚未确认。')).toBeInTheDocument()
    expect(api.getAssessmentConfirmation).not.toHaveBeenCalled()
  })
})
