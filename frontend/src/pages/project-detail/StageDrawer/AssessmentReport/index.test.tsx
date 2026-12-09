import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import AssessmentReport from '.'

vi.mock('../components/StageSurface', () => ({
  default: ({
    children,
    size,
    onHistory,
    onClose,
    title
  }: {
    children: React.ReactNode
    size?: string
    onHistory?: () => void
    onClose: () => void
    title: React.ReactNode
  }) => (
    <div aria-label="结果评估抽屉" role="region" data-width={size}>
      {title}
      {onHistory ? <button onClick={onHistory}>历史记录</button> : null}
      {children}
      <button onClick={onClose}>关闭</button>
    </div>
  )
}))
vi.mock('./components/AssessmentWorkspace', () => ({
  default: ({
    onConfirmedChange,
    onReportVisibleChange,
    onManualRepair
  }: {
    onConfirmedChange: (confirmed: boolean) => void
    onReportVisibleChange?: (available: boolean) => void
    onManualRepair?: () => void
  }) => (
    <div>
      当前复核工作台<button onClick={() => onConfirmedChange(true)}>确认清单</button>
      <button onClick={() => onReportVisibleChange?.(true)}>打开当前报告</button>
      {onManualRepair ? <button onClick={onManualRepair}>进入迁移修复</button> : null}
    </div>
  )
}))
vi.mock('./components/ReportHistory', () => ({
  default: ({ onOpen }: { onOpen: (reportId: string) => void }) => (
    <button onClick={() => onOpen('report-1')}>打开历史报告</button>
  )
}))
vi.mock('./components/HistoricalAssessmentReport', () => ({
  default: ({ reportId }: { reportId: string }) => <div>历史报告 {reportId}</div>
}))

const props = {
  projectId: 'project-1',
  visible: true,
  presentation: 'drawer' as const,
  onClose: vi.fn(),
  onStageChange: vi.fn()
}

describe('结果评估抽屉', () => {
  it('uses standard width while preparing and opens wide for current and historical reports', async () => {
    const user = userEvent.setup()
    render(<AssessmentReport {...props} />)
    const drawer = screen.getByRole('region', { name: '结果评估抽屉' })
    expect(drawer).toHaveAttribute('data-width', 'min(100vw, 1040px)')

    await user.click(screen.getByRole('button', { name: '历史记录' }))
    expect(drawer).toHaveAttribute('data-width', 'min(100vw, 1040px)')
    await user.click(screen.getByRole('button', { name: '打开历史报告' }))
    expect(drawer).toHaveAttribute('data-width', 'min(100vw, 1440px)')
    await user.click(screen.getByRole('button', { name: '返回历史记录' }))
    await user.click(screen.getByRole('button', { name: '返回当前概览' }))
    expect(drawer).toHaveAttribute('data-width', 'min(100vw, 1040px)')

    await user.click(screen.getByRole('button', { name: '打开当前报告' }))
    expect(drawer).toHaveAttribute('data-width', 'min(100vw, 1440px)')
  })

  it('forwards the confirmed workspace repair entry', async () => {
    const user = userEvent.setup()
    render(<AssessmentReport {...props} />)
    expect(screen.getByText('当前复核工作台')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '进入迁移修复' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '确认清单' }))
    await user.click(screen.getByRole('button', { name: '进入迁移修复' }))
    expect(props.onStageChange).toHaveBeenCalledWith('manual')
  })

  it('keeps historical reports in a read only view and returns to current state', async () => {
    const user = userEvent.setup()
    render(<AssessmentReport {...props} />)
    await user.click(screen.getByRole('button', { name: '历史记录' }))
    await user.click(screen.getByRole('button', { name: '打开历史报告' }))
    expect(screen.getByText('历史报告 report-1')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '返回历史记录' }))
    await user.click(screen.getByRole('button', { name: '返回当前概览' }))
    expect(screen.getByText('当前复核工作台')).toBeInTheDocument()
  })

  it('keeps the manual repair action out of the panel presentation', async () => {
    const user = userEvent.setup()
    render(<AssessmentReport {...props} presentation="panel" />)
    await user.click(screen.getByRole('button', { name: '确认清单' }))
    expect(screen.queryByRole('button', { name: '进入迁移修复' })).not.toBeInTheDocument()
  })
})
