import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ConfigProvider } from 'antd'
import type { ReactElement } from 'react'
import { describe, expect, it, vi } from 'vitest'

import { confirmedFix } from '@/test/assessment-confirmation-fixtures'
import { renderWithQueryClient as renderWithClient } from '@/test/test-utils'

import ReviewConfirmationFooter from './ReviewConfirmationFooter'
function renderWithQueryClient(ui: ReactElement) {
  const wrap = (content: ReactElement) => (
    <ConfigProvider theme={{ token: { motion: false } }}>{content}</ConfigProvider>
  )
  const view = renderWithClient(wrap(ui))
  return { ...view, rerender: (content: ReactElement) => view.rerender(wrap(content)) }
}
const counts = {
  total: 30,
  pendingReviewCount: 0,
  toFixCount: 4,
  excludedCount: 26,
  manualCount: 1
}
const base = {
  reportId: 'report-1',
  version: 3,
  counts,
  writable: true,
  pending: false,
  retryable: false,
  active: true,
  fresh: true,
  confirm: vi.fn().mockResolvedValue(true)
}
describe('confirmation footer', () => {
  it('keeps confirmation open after failure and closes only after a successful retry', async () => {
    const confirm = vi.fn().mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    renderWithQueryClient(<ReviewConfirmationFooter {...base} confirm={confirm} />)
    await userEvent.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
    await userEvent.click(screen.getByRole('button', { name: /^确\s*认$/ }))
    await waitFor(() => expect(confirm).toHaveBeenCalledTimes(1))
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: /^确\s*认$/ })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: /^确\s*认$/ }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(confirm).toHaveBeenCalledTimes(2)
  })
  it('blocks confirmation while global status is stale', () => {
    renderWithQueryClient(<ReviewConfirmationFooter {...base} fresh={false} />)
    expect(screen.getByRole('button', { name: '提交待修复清单（4）' })).toBeDisabled()
  })
  it('uses the shared compact confirmation and cancels without submitting', async () => {
    const confirm = vi.fn().mockResolvedValue(true)
    renderWithQueryClient(<ReviewConfirmationFooter {...base} confirm={confirm} />)
    await userEvent.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
    expect(screen.getByRole('dialog', { name: '确认提交待修复清单？' })).toHaveClass(
      'ant-modal-confirm'
    )
    expect(screen.getByText('将提交 4 项待修复问题，用于后续迁移修复。')).toBeInTheDocument()
    expect(screen.queryByText(/处置快照/)).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /^取\s*消$/ }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(confirm).not.toHaveBeenCalled()
  })
  it('keeps the captured version while using the latest confirmation callback', async () => {
    const original = vi.fn().mockResolvedValue(true),
      latest = vi.fn().mockResolvedValue(true)
    const view = renderWithQueryClient(<ReviewConfirmationFooter {...base} confirm={original} />)
    await userEvent.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
    view.rerender(<ReviewConfirmationFooter {...base} version={4} confirm={latest} />)
    await userEvent.click(screen.getByRole('button', { name: /^确\s*认$/ }))
    expect(original).not.toHaveBeenCalled()
    expect(latest).toHaveBeenCalledWith(3)
  })
  it('updates pending and global qualification while the confirmation is open', async () => {
    const confirm = vi.fn().mockResolvedValue(true)
    const view = renderWithQueryClient(<ReviewConfirmationFooter {...base} confirm={confirm} />)
    await userEvent.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
    view.rerender(<ReviewConfirmationFooter {...base} pending confirm={confirm} />)
    expect(screen.getByRole('button', { name: /^(?:loading\s*)?确\s*认$/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /^取\s*消$/ })).toBeDisabled()
    view.rerender(
      <ReviewConfirmationFooter
        {...base}
        counts={{ ...counts, pendingReviewCount: 1 }}
        confirm={confirm}
      />
    )
    expect(screen.getByRole('button', { name: /^确\s*认$/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /^取\s*消$/ })).toBeEnabled()
    expect(confirm).not.toHaveBeenCalled()
  })
  it('dismisses the confirmation when leaving and does not reopen it on return', async () => {
    const view = renderWithQueryClient(<ReviewConfirmationFooter {...base} />)
    await userEvent.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
    view.rerender(<ReviewConfirmationFooter {...base} active={false} />)
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    view.rerender(<ReviewConfirmationFooter {...base} />)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('blocks confirmation from global counts even if the visible page is ready', () => {
    renderWithQueryClient(
      <ReviewConfirmationFooter {...base} counts={{ ...counts, pendingReviewCount: 1 }} />
    )
    expect(screen.getByRole('button', { name: '还需复核 1 项' })).toBeDisabled()
    expect(screen.getByText('还有 1 项待复核，可优先处理。')).toBeInTheDocument()
  })
  it('reviews a captured version before submitting and permits empty lists', async () => {
    const user = userEvent.setup()
    const confirm = vi.fn().mockResolvedValue(true)
    renderWithQueryClient(
      <ReviewConfirmationFooter {...base} counts={{ ...counts, toFixCount: 0 }} confirm={confirm} />
    )
    await user.click(screen.getByRole('button', { name: '确认无需修复' }))
    await user.click(screen.getByRole('button', { name: /^确\s*认$/ }))
    expect(confirm).toHaveBeenCalledWith(3)
  })
  it('uses a real matching current confirmation for the repair entry, and revokes it after a change', async () => {
    const onManualRepair = vi.fn(),
      onConfirmedChange = vi.fn()
    const view = renderWithQueryClient(
      <ReviewConfirmationFooter
        {...base}
        currentFixList={confirmedFix()}
        onManualRepair={onManualRepair}
        onConfirmedChange={onConfirmedChange}
      />
    )
    await userEvent.click(screen.getByRole('button', { name: '进入迁移修复' }))
    expect(onManualRepair).toHaveBeenCalledOnce()
    view.rerender(
      <ReviewConfirmationFooter
        {...base}
        version={4}
        currentFixList={confirmedFix()}
        onManualRepair={onManualRepair}
        onConfirmedChange={onConfirmedChange}
      />
    )
    expect(screen.queryByRole('button', { name: '进入迁移修复' })).not.toBeInTheDocument()
    await waitFor(() => expect(onConfirmedChange).toHaveBeenLastCalledWith(false))
  })
  it('shows confirmed-empty distinctly and never exposes a repair entry', () => {
    renderWithQueryClient(
      <ReviewConfirmationFooter
        {...base}
        currentFixList={confirmedFix({ itemCount: 0, reasonCode: 'CONFIRMED_EMPTY' })}
        onManualRepair={vi.fn()}
      />
    )
    expect(screen.getByRole('button', { name: '已确认无需修复' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: '进入迁移修复' })).not.toBeInTheDocument()
  })
  it('keeps the footer in its supplied drawer location and clears it while inactive', async () => {
    const onFooterChange = vi.fn()
    const view = renderWithQueryClient(
      <ReviewConfirmationFooter {...base} onFooterChange={onFooterChange} />
    )
    expect(screen.queryByLabelText('报告清单操作')).not.toBeInTheDocument()
    await waitFor(() => expect(onFooterChange).toHaveBeenCalled())
    view.rerender(
      <ReviewConfirmationFooter {...base} active={false} onFooterChange={onFooterChange} />
    )
    await waitFor(() => expect(onFooterChange).toHaveBeenLastCalledWith(undefined))
  })
})

it('switches from confirmation to repair without reopening the old confirmation dialog', async () => {
  const confirm = vi.fn().mockResolvedValue(true),
    onManualRepair = vi.fn(),
    user = userEvent.setup()
  const view = renderWithQueryClient(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <ReviewConfirmationFooter {...base} confirm={confirm} />
    </ConfigProvider>
  )
  await user.click(screen.getByRole('button', { name: '提交待修复清单（4）' }))
  await user.click(screen.getByRole('button', { name: /^确\s*认$/ }))
  view.rerender(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <ReviewConfirmationFooter
        {...base}
        confirm={confirm}
        currentFixList={confirmedFix()}
        onManualRepair={onManualRepair}
      />
    </ConfigProvider>
  )
  await user.click(screen.getByRole('button', { name: '进入迁移修复' }))
  expect(onManualRepair).toHaveBeenCalledOnce()
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
})
