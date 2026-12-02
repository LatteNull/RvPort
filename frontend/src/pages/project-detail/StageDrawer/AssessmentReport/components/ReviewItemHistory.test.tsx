import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { createReviewItem } from '@/test/assessment-review-browser-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'

import ReviewItemHistory from './ReviewItemHistory'
const get = vi.hoisted(() => vi.fn())
vi.mock('@/api/project/assessment-review', () => ({ getAssessmentReviewItem: get }))
beforeEach(() => {
  get.mockReset()
})
describe('review audit details', () => {
  it('loads audit records lazily, exposes snapshots and paginates independently', async () => {
    const user = userEvent.setup()
    get.mockResolvedValue({
      ...createReviewItem(),
      history: {
        items: [
          {
            id: 'event',
            action: 'EXCLUDE',
            actorId: 'reviewer',
            createdAt: '2026-11-23T00:00:00Z',
            beforeValue: { reviewState: 'TO_FIX' },
            afterValue: { reviewState: 'EXCLUDED', exclusionReason: '经核对' }
          }
        ],
        total: 12,
        page: 1,
        pageSize: 10,
        hasMore: true
      }
    })
    renderWithQueryClient(<ReviewItemHistory reportId="r" itemId="i" />)
    expect(get).not.toHaveBeenCalled()
    await user.click(screen.getByText('复核记录'))
    expect(await screen.findByText('待修复 → 已排除')).toBeInTheDocument()
    expect(get).toHaveBeenCalledWith('r', 'i', {
      include: 'history',
      historyPage: 1,
      historyPageSize: 10
    })
    await user.click(screen.getByText('查看变更详情'))
    expect(screen.getByText(/"exclusionReason": "经核对"/)).toBeVisible()
    await user.click(screen.getByTitle('2'))
    await waitFor(() =>
      expect(get).toHaveBeenCalledWith('r', 'i', {
        include: 'history',
        historyPage: 2,
        historyPageSize: 10
      })
    )
  })
  it('allows retry after an audit failure and explains an empty history', async () => {
    get.mockRejectedValueOnce(new Error('offline')).mockResolvedValue({
      ...createReviewItem(),
      history: { items: [], total: 0, page: 1, pageSize: 10, hasMore: false }
    })
    const user = userEvent.setup()
    renderWithQueryClient(<ReviewItemHistory reportId="r" itemId="i" />)
    await user.click(screen.getByText('复核记录'))
    await user.click(await screen.findByRole('button', { name: '重试复核记录' }))
    expect(await screen.findByText('暂无人工复核记录。')).toBeInTheDocument()
  })
})
