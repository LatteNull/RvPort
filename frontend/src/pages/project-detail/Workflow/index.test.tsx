import { useState } from 'react'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent, { PointerEventsCheckLevel } from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import type { ProjectOverviewTask, ProjectWorkflowStatus } from '@/types/project'

import Workflow from './index'

import nodeStyles from './nodes/node.module.scss'

describe('Workflow desktop canvas', () => {
  const workflowStatus: ProjectWorkflowStatus = {
    projectId: 'project-1',
    currentStageId: 'env',
    stages: [
      { id: 'env', status: 'PENDING' },
      { id: 'assets', status: 'DONE' }
    ],
    activeEdgeIds: [],
    updatedAt: ''
  }

  it('offers one source-card action for pending versions and clears it after confirmation', () => {
    const openSource = vi.fn()
    const view = (pending: boolean, canConfirm: boolean) => (
      <Workflow
        workflowStatus={workflowStatus}
        sourceWorkspace={{ hasPendingBaseline: pending, canConfirmBaseline: canConfirm }}
        onOpenSourceWorkspace={openSource}
      />
    )
    const { rerender } = render(view(true, true))
    const action = screen.getByRole('button', { name: '去确认基线' })
    expect(action).toHaveAttribute('data-primary', 'true')
    const source = action.closest('[data-id="assets"]')!
    expect(source.querySelector('[data-baseline-warning]')).toHaveTextContent('源码已更新')
    fireEvent.click(action)
    expect(openSource).toHaveBeenCalledOnce()
    rerender(view(true, false))
    expect(source.querySelector('[data-baseline-warning]')).toHaveTextContent('源码已更新')
    const viewVersions = screen.getByRole('button', { name: '查看版本' })
    expect(viewVersions).toBeVisible()
    expect(viewVersions).not.toHaveAttribute('data-primary')
    fireEvent.click(viewVersions)
    expect(openSource).toHaveBeenCalledTimes(2)
    rerender(view(false, false))
    expect(source.querySelector('[data-baseline-warning]')).toBeNull()
    expect(source).toHaveTextContent('已完成')
    expect(screen.queryByRole('button', { name: '查看版本' })).toBeNull()
  })

  it('shows the baseline warning on scan and assessment until the source is confirmed', async () => {
    const status: ProjectWorkflowStatus = {
      ...workflowStatus,
      currentStageId: 'report',
      stages: [
        { id: 'assets', status: 'DONE' },
        { id: 'kb', status: 'DONE' },
        { id: 'report', status: 'PENDING', canStart: true }
      ]
    }
    const openStage = vi.fn()
    const view = (pending?: boolean, canConfirm = true) => (
      <Workflow
        workflowStatus={status}
        sourceWorkspace={
          pending === undefined ? undefined : { hasPendingBaseline: pending, canConfirmBaseline: canConfirm }
        }
        onStageClick={openStage}
      />
    )
    const { container, rerender } = render(view())
    const scan = container.querySelector('[data-id="kb"]')!
    const report = container.querySelector('[data-id="report"]')!
    expect(scan).toHaveTextContent('已完成')
    expect(screen.getByRole('button', { name: '进入评估' })).toBeVisible()
    for (const canConfirm of [true, false]) {
      rerender(view(true, canConfirm))
      expect(screen.getAllByText('等待基线确认')).toHaveLength(2)
      expect(scan.querySelector('[data-baseline-warning]')).toHaveTextContent('等待基线确认')
      expect(report.querySelector('[data-baseline-warning]')).toHaveTextContent('等待基线确认')
      expect(report).not.toHaveTextContent('建议下一步')
      expect(screen.queryByRole('button', { name: '进入评估' })).toBeNull()
    }
    await userEvent.hover(report.querySelector('[data-baseline-warning]')!)
    expect(await screen.findByRole('tooltip')).toHaveTextContent('请先到源码管理确认基线。')
    fireEvent.keyDown(report, { key: 'Enter' })
    expect(openStage).toHaveBeenCalledWith('report')
    rerender(view(false))
    expect(screen.queryByText('等待基线确认')).toBeNull()
    expect(scan).toHaveTextContent('已完成')
    expect(screen.getByRole('button', { name: '进入评估' })).toBeVisible()
  })

  it('places the completed main-line check on the stage icon and retains a readable hint', () => {
    const status: ProjectWorkflowStatus = {
      ...workflowStatus,
      currentStageId: 'kb',
      stages: [
        { id: 'assets', status: 'DONE' },
        { id: 'env', status: 'DONE' },
        { id: 'kb', status: 'RUNNING' }
      ]
    }
    const { container } = render(<Workflow workflowStatus={status} />)
    const source = container.querySelector('[data-id="assets"]')
    const environment = container.querySelector('[data-id="env"]')
    const scan = container.querySelector('[data-id="kb"]')

    expect(source?.querySelector(`.${nodeStyles.completionMark}`)?.parentElement).toHaveAttribute(
      'aria-hidden',
      'true'
    )
    expect(source?.querySelector(`.${nodeStyles.stageHint}`)).toHaveTextContent('已完成')
    expect(source?.querySelector(`.${nodeStyles.stageHint} svg`)).not.toBeInTheDocument()
    expect(environment?.querySelector(`.${nodeStyles.stageHint} svg`)).toBeInTheDocument()
    expect(scan?.querySelector(`.${nodeStyles.completionMark}`)).not.toBeInTheDocument()
  })

  it('shows the approved grouping and locates the common prerequisite without navigating', async () => {
    const onStageClick = vi.fn()
    const user = userEvent.setup()
    const { container } = render(
      <Workflow workflowStatus={workflowStatus} onStageClick={onStageClick} />
    )
    expect(screen.getByText('推荐主线')).toBeInTheDocument()
    expect(screen.getByText('修复后验证与优化')).toBeInTheDocument()
    expect(screen.getByText('共同前置')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '查看全图' })).toHaveTextContent('查看全图')
    expect(screen.queryByLabelText('Workflow 图例')).not.toBeInTheDocument()

    expect(screen.queryByRole('button', { name: '返回验证与优化' })).not.toBeInTheDocument()
    const locate = screen.getByRole('button', { name: '定位共同前置：环境管理' })
    locate.focus()
    await user.keyboard('{Enter}')
    expect(onStageClick).not.toHaveBeenCalled()
    expect(container.querySelector('[data-id="env"] [data-status]')).toHaveAttribute(
      'data-relationship-focused',
      'true'
    )
    expect(container.querySelector('[data-tone="optimization-test"]')).toHaveAttribute(
      'data-relationship-focused',
      'true'
    )
    fireEvent.click(container.querySelector('.react-flow__pane')!)
    expect(container.querySelector('[data-tone="optimization-test"]')).not.toHaveAttribute(
      'data-relationship-focused'
    )
    const returnButton = screen.getByRole('button', { name: '返回验证与优化' })
    expect(returnButton).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(screen.queryByRole('button', { name: '返回验证与优化' })).not.toBeInTheDocument()
    expect(locate).toHaveFocus()
    expect(onStageClick).not.toHaveBeenCalled()
  })

  it('restores the original viewport after a repeated environment jump', async () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList)
    const { container } = render(<Workflow workflowStatus={workflowStatus} />)
    const viewport = container.querySelector<HTMLElement>('.react-flow__viewport')!
    const original = viewport.style.transform
    const user = userEvent.setup({ pointerEventsCheck: PointerEventsCheckLevel.Never })
    const locate = screen.getByRole('button', { name: '定位共同前置：环境管理' })

    await user.click(locate)
    await waitFor(() => expect(viewport.style.transform).not.toBe(original))
    await user.click(locate)
    await user.click(screen.getByRole('button', { name: '返回验证与优化' }))
    await waitFor(() => expect(viewport.style.transform).toBe(original))
  })

  it('returns from the full diagram to the current stage at a readable zoom without opening it', async () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList)
    const onStageClick = vi.fn()
    const { container } = render(
      <Workflow
        workflowStatus={workflowStatus}
        selectedStageId="assets"
        onStageClick={onStageClick}
      />
    )
    const viewport = container.querySelector<HTMLElement>('.react-flow__viewport')!
    const user = userEvent.setup({ pointerEventsCheck: PointerEventsCheckLevel.Never })
    await user.click(screen.getByRole('button', { name: '查看全图' }))
    const full = viewport.style.transform
    const back = screen.getByRole('button', { name: '回到当前阶段' })
    await user.click(back)
    await waitFor(() => expect(viewport.style.transform).not.toBe(full))
    expect(viewport.style.transform).toContain('scale(0.625)')
    expect(container.querySelector('[data-id="env"] [data-current-stage]')).toBeInTheDocument()
    expect(container.querySelector('[data-id="assets"] [data-selected]')).toBeInTheDocument()
    expect(onStageClick).not.toHaveBeenCalled()
  })

  it('pulses executing tasks and distinguishes source builds from target validation and queues', () => {
    const summary = { progress: null, message: null }
    const recentTasks: ProjectOverviewTask[] = [
      {
        ...summary,
        id: 'a',
        type: 'BUILD_VALIDATION',
        status: 'RUNNING',
        resource: { mode: 'SOURCE_ONLY' }
      },
      {
        ...summary,
        id: 'b',
        type: 'BUILD_VALIDATION',
        status: 'QUEUED',
        resource: { mode: 'BOTH' }
      },
      { ...summary, id: 'c', type: 'KB_SCAN', status: 'RUNNING' },
      { ...summary, id: 'd', type: 'ENV_COLLECT', status: 'SUCCEEDED' }
    ]
    const { container, rerender } = render(
      <Workflow workflowStatus={workflowStatus} recentTasks={recentTasks} />
    )
    const executing = () =>
      [...container.querySelectorAll('[data-executing]')].map((node) =>
        node.closest('[data-id]')?.getAttribute('data-id')
      )
    expect(executing()).toEqual(['x86-build', 'kb'])
    rerender(<Workflow workflowStatus={workflowStatus} recentTasks={[]} />)
    expect(executing()).toEqual([])
  })

  it('shows specialist names without statuses or skip actions', () => {
    render(
      <Workflow
        workflowStatus={{
          ...workflowStatus,
          stages: [
            ...workflowStatus.stages,
            {
              id: 'memory-order-analysis',
              status: 'DONE',
              analysisStatus: 'PARTIAL'
            }
          ]
        }}
      />
    )
    const node = screen.getByText('强弱内存分析').closest('[data-status]')
    expect(node?.textContent).toBe('强弱内存分析')
    expect(screen.getByText('浮点精度扫描').closest('[data-status]')?.textContent).toBe(
      '浮点精度扫描'
    )
  })

  it('opens test conditions and comparison records independently of build verification', () => {
    const onStageClick = vi.fn()
    render(
      <Workflow
        onStageClick={onStageClick}
        workflowStatus={{
          ...workflowStatus,
          stages: [
            { id: 'build', status: 'BLOCKED' },
            { id: 'test', status: 'PENDING', canStart: false }
          ]
        }}
      />
    )
    expect(screen.getByText('暂不可发起')).toBeInTheDocument()
    expect(screen.queryByText('缺少双端构建产物')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '自动化测试：查看条件' }))
    expect(onStageClick).toHaveBeenCalledExactlyOnceWith('test')
    fireEvent.click(screen.getByRole('button', { name: '查看结果比对' }))
    expect(onStageClick).toHaveBeenLastCalledWith('test-comparison')
    expect(screen.getByText('暂未接入')).toBeInTheDocument()
  })

  it('offers test configuration when the backend reports usable build artifacts', () => {
    const onStageClick = vi.fn()
    render(
      <Workflow
        onStageClick={onStageClick}
        workflowStatus={{
          ...workflowStatus,
          stages: [{ id: 'test', status: 'PENDING', canStart: true }]
        }}
      />
    )

    expect(screen.queryByText('暂不可发起')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '自动化测试：配置测试' }))
    expect(onStageClick).toHaveBeenCalledExactlyOnceWith('test')
  })

  it('keeps the migration entry keyboard accessible and independent of the report action', async () => {
    const onStageClick = vi.fn()
    const user = userEvent.setup()
    render(
      <Workflow
        onStageClick={onStageClick}
        workflowStatus={{
          ...workflowStatus,
          currentStageId: 'report',
          stages: [{ id: 'report', status: 'PENDING', canStart: true }]
        }}
      />
    )

    const migration = screen.getByRole('button', { name: '进入修复' })
    const assessment = screen.getByRole('button', { name: '进入评估' })
    expect(migration.parentElement).toHaveTextContent('按需修复')
    expect(migration).not.toHaveAttribute('data-primary')
    expect(assessment).toHaveAttribute('data-primary', 'true')
    migration.focus()
    await user.keyboard('{Enter}')
    expect(onStageClick).toHaveBeenCalledExactlyOnceWith('manual')
  })

  it('labels only the actionable recommendation and removes the label when it starts', () => {
    const available: ProjectWorkflowStatus = {
      ...workflowStatus,
      currentStageId: 'report',
      stages: [
        { id: 'report', status: 'PENDING', canStart: true },
        { id: 'build', status: 'PENDING', canStart: true }
      ]
    }
    const { rerender } = render(<Workflow workflowStatus={available} />)
    expect(screen.getAllByText('建议下一步')).toHaveLength(1)
    const recommendation = screen.getByText('建议下一步')
    expect(recommendation.closest('[data-id]')).toHaveAttribute('data-id', 'report')
    expect(recommendation.parentElement).toHaveAttribute('aria-current', 'step')
    expect(recommendation.nextElementSibling).toHaveTextContent('可以开始')
    rerender(
      <Workflow
        workflowStatus={{
          ...available,
          stages: [{ id: 'report', status: 'PENDING', canStart: false }]
        }}
      />
    )
    expect(screen.queryByText('建议下一步')).not.toBeInTheDocument()
    rerender(
      <Workflow workflowStatus={{ ...available, stages: [{ id: 'report', status: 'RUNNING' }] }} />
    )
    expect(screen.queryByText('建议下一步')).not.toBeInTheDocument()
  })

  it('highlights report sources and clears every relationship highlight on exit', () => {
    const { container } = render(<Workflow workflowStatus={workflowStatus} />)
    const report = container.querySelector('[data-id="report"]')!
    fireEvent.mouseEnter(report)
    expect(container.querySelector('[data-inspecting="true"]')).toBeInTheDocument()
    expect(container.querySelector('[data-id="kb"] [data-neighbor-highlight]')).toBeInTheDocument()
    expect(
      container.querySelector('[data-id="manual"] [data-neighbor-highlight]')
    ).toBeInTheDocument()
    expect(
      container.querySelector('[data-id="floating-point-analysis"] [data-neighbor-highlight]')
    ).toBeInTheDocument()
    expect(
      container.querySelector('[data-id="project"] [data-neighbor-highlight]')
    ).not.toBeInTheDocument()
    fireEvent.mouseLeave(report)
    expect(container.querySelector('[data-inspecting]')).not.toBeInTheDocument()
    expect(container.querySelector('[data-neighbor-highlight]')).not.toBeInTheDocument()
  })

  it('highlights the assessment card while inspecting a supplemental analysis', () => {
    const { container } = render(<Workflow workflowStatus={workflowStatus} />)
    fireEvent.mouseEnter(container.querySelector('[data-id="memory-order-analysis"]')!)
    expect(
      container.querySelector('[data-id="report"] [data-neighbor-highlight]')
    ).toBeInTheDocument()
    expect(
      container.querySelector('[data-id="floating-point-analysis"] [data-neighbor-highlight]')
    ).not.toBeInTheDocument()
  })

  it('uses static source highlighting when Tab enters the report and clears it when focus leaves', async () => {
    const { container } = render(
      <>
        <Workflow workflowStatus={workflowStatus} />
        <button>画布之外</button>
      </>
    )
    const preceding = container.querySelector<HTMLElement>('[data-id="floating-point-analysis"]')!
    const report = container.querySelector<HTMLElement>('[data-id="report"]')!
    const matches = report.matches.bind(report)
    vi.spyOn(report, 'matches').mockImplementation((selector) =>
      selector === ':focus-visible' ? true : matches(selector)
    )
    act(() => preceding.focus())
    await userEvent.tab()
    expect(report).toHaveFocus()
    expect(
      container.querySelector('[data-id="rv-dependency-analysis"] [data-neighbor-highlight]')
    ).toBeInTheDocument()
    expect(container.querySelector('[data-sweeping]')).not.toBeInTheDocument()
    act(() => screen.getByRole('button', { name: '画布之外' }).focus())
    expect(container.querySelector('[data-inspecting]')).not.toBeInTheDocument()
  })

  it('keeps the current stage and externally controlled selection independent', () => {
    const { rerender } = render(
      <Workflow selectedStageId="assets" workflowStatus={workflowStatus} onStageClick={vi.fn()} />
    )
    const current = screen.getByText('环境管理', { selector: 'strong' }).closest('[data-status]')
    const selected = screen.getByText('源码管理').closest('[data-status]')

    expect(current).toHaveAttribute('data-current-stage', 'true')
    expect(current).toHaveAttribute('aria-current', 'step')
    expect(current).toHaveAttribute('aria-label', '建议下一步：环境管理')
    expect(current).not.toHaveAttribute('data-selected')
    expect(selected).toHaveAttribute('data-selected', 'true')
    expect(selected).not.toHaveAttribute('data-current-stage')

    rerender(
      <Workflow selectedStageId="env" workflowStatus={workflowStatus} onStageClick={vi.fn()} />
    )
    expect(current).toHaveAttribute('data-current-stage', 'true')
    expect(current).toHaveAttribute('data-selected', 'true')
    expect(selected).not.toHaveAttribute('data-selected')

    rerender(<Workflow workflowStatus={workflowStatus} onStageClick={vi.fn()} />)
    expect(current).toHaveAttribute('data-current-stage', 'true')
    expect(current).not.toHaveAttribute('data-selected')
  })

  it('opens the clicked stage with its identity while retaining the current workflow stage', async () => {
    const onStageClick = vi.fn()
    function Selection() {
      const [selectedStageId, setSelected] = useState<string>()
      return (
        <>
          <Workflow
            workflowStatus={workflowStatus}
            selectedStageId={selectedStageId}
            onStageClick={(id) => {
              onStageClick(id)
              setSelected(id)
            }}
          />
          <button onClick={() => setSelected(undefined)}>关闭所选阶段</button>
        </>
      )
    }
    render(<Selection />)
    const current = screen.getByText('环境管理', { selector: 'strong' }).closest('[data-status]')!
    const source = screen.getByText('源码管理').closest('[data-status]')!
    fireEvent.click(screen.getByText('源码管理'))
    expect(onStageClick).toHaveBeenCalledExactlyOnceWith('assets')
    expect(source).toHaveAttribute('data-selected', 'true')
    expect(current).toHaveAttribute('data-current-stage', 'true')
    expect(current).not.toHaveAttribute('data-selected')
    fireEvent.click(screen.getByText('环境管理', { selector: 'strong' }))
    expect(onStageClick).toHaveBeenLastCalledWith('env')
    expect(onStageClick).toHaveBeenCalledTimes(2)
    expect(current).toHaveAttribute('data-selected', 'true')
    expect(source).not.toHaveAttribute('data-selected')
    fireEvent.click(screen.getByRole('button', { name: '关闭所选阶段' }))
    expect(current).not.toHaveAttribute('data-selected')
    expect(current).toHaveAttribute('aria-current', 'step')
    expect(onStageClick).toHaveBeenCalledTimes(2)
  })

  it('does not open stages when a group or the canvas is clicked, and uses the latest callback', async () => {
    const first = vi.fn(),
      latest = vi.fn()
    const view = render(<Workflow workflowStatus={workflowStatus} onStageClick={first} />)
    const groups = view.container.querySelectorAll('.react-flow__node-workflow-group')
    expect(groups.length).toBeGreaterThan(0)
    expect(view.container.querySelector('.react-flow__node-workflow-gateway')).toBeNull()
    expect(view.container.querySelector('[data-handleid="artifacts"]')).not.toBeNull()
    expect(screen.queryByText('0/2')).not.toBeInTheDocument()
    for (const node of groups) {
      fireEvent.click(node)
    }
    const pane = view.container.querySelector('.react-flow__pane')!
    fireEvent.click(pane)
    expect(first).not.toHaveBeenCalled()
    view.rerender(<Workflow workflowStatus={workflowStatus} onStageClick={latest} />)
    fireEvent.click(screen.getByText('源码管理'))
    expect(latest).toHaveBeenCalledExactlyOnceWith('assets')
    expect(first).not.toHaveBeenCalled()
  })

  it('opens the focused stage once with Enter, preserves the current stage and uses the latest callback', async () => {
    const first = vi.fn(),
      latest = vi.fn()
    function KeyboardSelection({ notify }: { notify: (id: string) => void }) {
      const [selected, setSelected] = useState<string>()
      return (
        <Workflow
          workflowStatus={workflowStatus}
          selectedStageId={selected}
          onStageClick={(id) => {
            notify(id)
            setSelected(id)
          }}
        />
      )
    }
    const view = render(<KeyboardSelection notify={first} />)
    const stage = screen.getByText('源码管理').closest('.react-flow__node') as HTMLElement
    expect(stage).toHaveAttribute('tabindex', '0')
    act(() => stage.focus())
    expect(stage).toHaveFocus()
    const actor = userEvent.setup()
    await actor.keyboard('{Enter}')
    expect(first).toHaveBeenCalledExactlyOnceWith('assets')
    expect(screen.getByText('源码管理').closest('[data-status]')).toHaveAttribute(
      'data-selected',
      'true'
    )
    expect(
      screen.getByText('环境管理', { selector: 'strong' }).closest('[data-status]')
    ).toHaveAttribute('data-current-stage', 'true')
    view.rerender(<KeyboardSelection notify={latest} />)
    await actor.keyboard('{Enter}')
    expect(latest).toHaveBeenCalledExactlyOnceWith('assets')
    expect(first).toHaveBeenCalledOnce()
    fireEvent.keyDown(stage, { key: 'Enter', repeat: true })
    fireEvent.keyDown(stage, { key: 'Enter', isComposing: true })
    await actor.keyboard('{Escape}')
    for (const node of view.container.querySelectorAll(
      '.react-flow__node-workflow-group, .react-flow__pane'
    )) {
      fireEvent.keyDown(node, { key: 'Enter' })
    }
    expect(latest).toHaveBeenCalledOnce()
  })

  it.each(['PENDING', 'RUNNING', 'BLOCKED'] as const)(
    'preserves %s business status on the current and selected stage',
    (status) => {
      render(
        <Workflow
          selectedStageId="env"
          workflowStatus={{ ...workflowStatus, stages: [{ id: 'env', status }] }}
          onStageClick={vi.fn()}
        />
      )
      const node = screen.getByText('环境管理', { selector: 'strong' }).closest('[data-status]')

      expect(node).toHaveAttribute('data-current-stage', 'true')
      expect(node).toHaveAttribute('data-selected', 'true')
      expect(node).toHaveAttribute('data-status', status.toLowerCase())
      expect(node).toHaveAttribute(
        'aria-label',
        `${status === 'PENDING' ? '建议下一步' : '当前阶段'}：环境管理`
      )
    }
  )

  it('does not switch to a mobile-only navigation when the viewport is narrow', () => {
    vi.spyOn(window, 'matchMedia').mockImplementation(
      (query) =>
        ({
          addEventListener: vi.fn(),
          addListener: vi.fn(),
          dispatchEvent: vi.fn(),
          matches: query.includes('max-width'),
          media: query,
          onchange: null,
          removeEventListener: vi.fn(),
          removeListener: vi.fn()
        }) as unknown as MediaQueryList
    )

    render(<Workflow onStageClick={vi.fn()} />)

    expect(screen.queryByRole('region', { name: '项目阶段导航' })).not.toBeInTheDocument()
    expect(screen.getByText('项目基础配置')).toBeInTheDocument()
  })
})
