import { MemoryRouter } from 'react-router'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'

import { renderWithQueryClient } from '@/test/test-utils'

import ReportMigrationSummary from './ReportMigrationSummary'

afterEach(() => vi.unstubAllGlobals())

it.each(['available', 'empty', 'different-report', 'failed-download'] as const)(
  'reads a fixed report on demand (%s)',
  async (scenario) => {
    const load = vi.fn().mockResolvedValue(
      new Response(
        JSON.stringify({
          projectId: 'p',
          reportId: scenario === 'different-report' ? 'old' : 'r',
          migrationResult: {
            available: scenario !== 'empty',
            runId: 'run',
            itemCount: 4,
            doneCount: 1,
            pendingCount: 0
          }
        }),
        { status: scenario === 'failed-download' ? 404 : 200 }
      )
    )
    vi.stubGlobal('fetch', load)
    renderWithQueryClient(
      <MemoryRouter>
        <ReportMigrationSummary projectId="p" reportId="r" />
      </MemoryRouter>
    )
    expect(load).not.toHaveBeenCalled()
    const toggle = screen.getByRole('button', { name: '报告引用的迁移运行' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    await userEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    if (scenario === 'available') {
      expect(await screen.findByRole('link', { name: '查看迁移运行 run' })).toHaveAttribute(
        'href',
        '/projects/p/workflow/manual/runs/run?view=review'
      )
      expect(screen.getByText(/共 4 项/)).toHaveTextContent('已迁移 1 项 · 待处理 0 项')
    } else if (scenario === 'empty') {
      expect(await screen.findByText('这份报告没有关联的迁移运行。')).toBeVisible()
    } else {
      expect(await screen.findByRole('alert')).toHaveTextContent('迁移摘要读取失败')
    }
    await userEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(document.getElementById(toggle.getAttribute('aria-controls')!)).not.toBeVisible()
    expect(load).toHaveBeenCalledWith('/api/reports/r/download?format=JSON', {
      signal: expect.anything()
    })
  }
)
