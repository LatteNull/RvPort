import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { getProjectTestComparisons } from '@/api/project/automated-test'
import { createTestComparison } from '@/test/automated-test-fixtures'

import TestComparison from './index'

vi.mock('@/api/project/automated-test', () => ({ getProjectTestComparisons: vi.fn() }))

const loadComparisons = vi.mocked(getProjectTestComparisons)

function renderStage(visible = true, onStageChange = vi.fn()) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <TestComparison
        projectId="project-1"
        visible={visible}
        onStageChange={onStageChange}
        onClose={vi.fn()}
      />
    </QueryClientProvider>
  )
}

describe('结果比对入口', () => {
  beforeEach(() => loadComparisons.mockReset())

  it('reads existing records for the opened project without creating jobs', async () => {
    loadComparisons.mockResolvedValue({
      items: [
        createTestComparison({
          summary: '已有比对结果',
          status: 'SUCCEEDED',
          overallStatus: 'DIFFERENT_BLOCKING'
        })
      ],
      page: 1,
      pageSize: 20,
      total: 1,
      hasMore: false
    })
    renderStage()
    expect(await screen.findByText('已有比对结果')).toBeInTheDocument()
    expect(screen.getByText('双端测试结果存在阻断性差异')).toBeVisible()
    expect(loadComparisons).toHaveBeenCalledExactlyOnceWith('project-1', { page: 1, pageSize: 20 })
  })

  it('reports load failure and allows retry into the empty state', async () => {
    loadComparisons.mockRejectedValueOnce(new Error('无法读取')).mockResolvedValue({
      items: [],
      page: 1,
      pageSize: 20,
      total: 0,
      hasMore: false
    })
    const navigate = vi.fn()
    renderStage(true, navigate)
    expect(await screen.findByText('比对记录加载失败')).toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: '重试加载比对记录' }))
    expect(
      await screen.findByRole('heading', { name: '等待双端自动化测试结果' })
    ).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveAttribute('data-variant', 'waiting')
    await userEvent.click(screen.getByRole('button', { name: '前往自动化测试' }))
    expect(navigate).toHaveBeenCalledWith('test')
  })

  it('leaves queries dormant when the stage is closed', () => {
    renderStage(false)
    expect(loadComparisons).not.toHaveBeenCalled()
  })
})
