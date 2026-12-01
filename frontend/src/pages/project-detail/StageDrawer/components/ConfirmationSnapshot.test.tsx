import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { confirmationDetail, confirmedItem } from '@/test/assessment-confirmation-fixtures'
import { renderWithQueryClient } from '@/test/test-utils'

import ConfirmationSnapshot from './ConfirmationSnapshot'
describe('immutable confirmation snapshot', () => {
  it('shows frozen evidence, manual content and unlocated entries without write controls', async () => {
    const manual = confirmedItem({
      itemId: 'manual',
      snapshot: {
        report_id: 'report-1',
        origin: 'MANUAL',
        title: '人工快照',
        manual_details: {
          description: '原人工描述',
          repairReason: '原人工修复原因',
          snippet: 'int old;'
        }
      }
    })
    renderWithQueryClient(
      <ConfirmationSnapshot
        detail={confirmationDetail({
          availableForCurrentWorkflow: false,
          items: [confirmedItem(), manual],
          total: 2
        })}
        page={1}
        onPage={vi.fn()}
      />
    )
    expect(screen.getByText('确认时证据')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '人工快照 · 待修复' }))
    expect(screen.getByText('无源码定位')).toBeInTheDocument()
    expect(screen.getByText('原人工修复原因')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /排除|恢复|加入/ })).not.toBeInTheDocument()
  })
  it('shows confirmed empty with exclusions and paginates the snapshot independently', async () => {
    const onPage = vi.fn()
    renderWithQueryClient(
      <ConfirmationSnapshot
        detail={confirmationDetail({
          itemCount: 0,
          total: 21,
          items: [confirmedItem({ reviewState: 'EXCLUDED' })],
          confirmationState: 'CONFIRMED_EMPTY'
        })}
        page={1}
        onPage={onPage}
      />
    )
    expect(screen.getByText(/已确认无需修复/)).toBeInTheDocument()
    await userEvent.click(screen.getByTitle('2'))
    expect(onPage).toHaveBeenCalledWith(2)
  })
})
