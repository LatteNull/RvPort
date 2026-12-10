import { MemoryRouter } from 'react-router'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ConfigProvider } from 'antd'
import { describe, expect, it, vi } from 'vitest'

import { createPatchModels } from '@/pages/project-detail/components/PatchView/models'

import { evidence, example, listings, reviewFile, scanFinding } from './fixture'
import {
  demoPauseMs,
  hasSeenProjectOnboarding,
  migrateOnboardingReminder,
  rememberProjectOnboarding
} from './model'
import ProjectActions from './ProjectActions'

vi.mock('@/pages/project-detail/Workflow', () => ({
  default: ({
    focusedStageId,
    onStagePositioned,
    onStageClick
  }: {
    focusedStageId: string
    onStagePositioned: (node: HTMLElement | null) => void
    onStageClick: (id: string) => void
  }) => (
    <div data-testid="workflow-preview">
      <button
        key={focusedStageId}
        ref={onStagePositioned}
        data-id={focusedStageId}
        onClick={() => onStageClick(focusedStageId)}
      >
        {focusedStageId}
      </button>
    </div>
  )
}))

function showActions(userId: string, onCreate = vi.fn(), replay = false) {
  return render(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <MemoryRouter
        initialEntries={[{ pathname: '/home', search: replay ? '?guide=welcome' : '' }]}
      >
        <ProjectActions
          key={userId}
          userId={userId}
          onCreate={onCreate}
          renderProjects={(actions) => actions}
        />
      </MemoryRouter>
    </ConfigProvider>
  )
}

async function beginTour(actor: ReturnType<typeof userEvent.setup>) {
  await actor.click(await screen.findByRole('button', { name: '开始导览' }))
  await screen.findByRole('group', { name: '新建项目导览' })
}

async function advanceFromSpotlight(actor: ReturnType<typeof userEvent.setup>) {
  await actor.click(screen.getByRole('button', { name: '进入源码管理' }))
  await screen.findByRole('group', { name: '源码管理导览' })
}

async function clickButton(actor: ReturnType<typeof userEvent.setup>, name: string) {
  await actor.click(await screen.findByRole('button', { name }))
}

describe('项目首页导览', () => {
  it('迁移差异与扫描依据和完成提示的源码逐行一致', () => {
    const { original, modified } = createPatchModels(reviewFile.diff!)
    expect(reviewFile.path).toBe(scanFinding.filePath)
    expect(original.value).toBe(evidence.snippet)
    expect(original.value).toBe(listings.x86.lines.join('\n'))
    expect(modified.value).toBe(listings.riscv.lines.join('\n'))
    expect(original.value.split('\n')[original.lineNumbers.indexOf(example.line)]).toContain('cmovl eax, esi')
    expect(modified.value.split('\n')[modified.lineNumbers.indexOf(example.line)]).toContain('max a0, a0, a1')
  })

  it('展示和迁移旧版记录后均在满七天时恢复提醒', () => {
    const start = Date.now()
    const clock = vi.spyOn(Date, 'now').mockReturnValue(start)
    const week = 7 * 86400000
    try {
      localStorage.setItem('rvport.project-onboarding.v1.legacy', 'dismissed')
      migrateOnboardingReminder('legacy')
      localStorage.setItem('rvport.project-onboarding.opt-out.muted', 'true')
      migrateOnboardingReminder('muted')
      expect(hasSeenProjectOnboarding('muted')).toBe(true)
      rememberProjectOnboarding('weekly')
      localStorage.setItem('rvport.project-onboarding.opt-out.weekly', 'true')
      clock.mockReturnValue(start + week - 1)
      expect(hasSeenProjectOnboarding('weekly')).toBe(true)
      clock.mockReturnValue(start + week)
      expect(hasSeenProjectOnboarding('weekly')).toBe(false)
      expect(hasSeenProjectOnboarding('legacy')).toBe(false)
      expect(hasSeenProjectOnboarding('muted')).toBe(false)
      migrateOnboardingReminder('weekly')
      expect(hasSeenProjectOnboarding('weekly')).toBe(false)
      localStorage.setItem('rvport.project-onboarding.v1.invalid', '{')
      expect(hasSeenProjectOnboarding('invalid')).toBe(false)
    } finally {
      clock.mockRestore()
    }
  })

  it('永久静音记录迁移一次，之后按原到期时间恢复提醒', () => {
    const start = Date.now()
    const week = 7 * 86400000
    const clock = vi.spyOn(Date, 'now').mockReturnValue(start)
    try {
      localStorage.setItem('rvport.project-onboarding.v1.quiet', JSON.stringify({ muted: true }))
      expect(hasSeenProjectOnboarding('quiet')).toBe(true)
      migrateOnboardingReminder('quiet')
      expect(hasSeenProjectOnboarding('separate-account')).toBe(false)
      clock.mockReturnValue(start + week - 1)
      migrateOnboardingReminder('quiet')
      expect(hasSeenProjectOnboarding('quiet')).toBe(true)
      clock.mockReturnValue(start + week)
      expect(hasSeenProjectOnboarding('quiet')).toBe(false)
    } finally {
      clock.mockRestore()
    }
  })

  it('欢迎页出现即记录，跳过后旧重看链接也遵循缓存，账号互相独立', async () => {
    const actor = userEvent.setup()
    const first = showActions('first-visit')

    const welcome = await screen.findByRole('dialog', { name: '哪次测量的温度更高？' })
    expect(within(welcome).getByRole('list', { name: '迁移流程' }).children).toHaveLength(5)
    expect(within(welcome).getByRole('mark')).toHaveTextContent('cmovl')
    expect(within(welcome).queryByRole('complementary')).not.toBeInTheDocument()
    expect(hasSeenProjectOnboarding('first-visit')).toBe(true)
    await actor.click(screen.getByRole('button', { name: '进入项目列表' }))
    expect(hasSeenProjectOnboarding('first-visit')).toBe(true)
    first.unmount()

    const revisit = showActions('first-visit')
    expect(screen.queryByRole('button', { name: '开始导览' })).not.toBeInTheDocument()
    revisit.unmount()
    const manual = showActions('first-visit', vi.fn(), true)
    expect(screen.queryByRole('button', { name: '开始导览' })).not.toBeInTheDocument()
    manual.unmount()
    showActions('another-user')
    await waitFor(() => expect(screen.getByRole('button', { name: '开始导览' })).toBeVisible())
  })

  it('浏览器禁用存储时当前会话仍抑制重复提醒', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked')
    })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked')
    })
    const actor = userEvent.setup()
    const first = showActions('storage-blocked')
    await actor.click(await screen.findByRole('button', { name: '进入项目列表' }))
    first.unmount()

    const revisit = showActions('storage-blocked')
    expect(screen.queryByRole('button', { name: '开始导览' })).not.toBeInTheDocument()
    revisit.unmount()
    showActions('storage-blocked', vi.fn(), true)
    expect(screen.queryByRole('button', { name: '开始导览' })).not.toBeInTheDocument()
  })

  it('开始与完成弹窗说明七天提醒，返回列表后可新建项目', async () => {
    const actor = userEvent.setup()
    const onCreate = vi.fn()
    showActions('empty-account', onCreate)
    await waitFor(() => expect(screen.getByText('每七天提醒一次')).toBeVisible())
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    await beginTour(actor)
    await advanceFromSpotlight(actor)
    const canvas = await screen.findByTestId('workflow-preview')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: '导览路线' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '新手引导' })).not.toBeInTheDocument()
    expect(screen.getByText('点击「源码管理」节点')).toBeVisible()
    expect(screen.queryByRole('button', { name: '上传源码' })).toBeNull()
    await actor.click(within(canvas).getByRole('button', { name: 'assets' }))
    expect(screen.getByText('本例上传 ZIP，也可从 Git 导入。')).toBeVisible()
    expect(screen.getByRole('button', { name: '上传源码' })).toBeVisible()
    for (const name of ['进入知识库扫描', '进入结果评估', '进入迁移修复']) await clickButton(actor, name)
    const repair = await screen.findByRole('group', { name: '迁移修复导览' })
    expect(screen.getByTestId('workflow-preview')).toBe(canvas)
    expect(canvas).toHaveTextContent('manual')
    expect(within(repair).getByRole('button', { name: '完成引导' })).toBeVisible()
    await clickButton(actor, '完成引导')

    const completion = await screen.findByRole('dialog', { name: '最高温仍是 23°C' })
    expect(onCreate).not.toHaveBeenCalled()
    expect(hasSeenProjectOnboarding('empty-account')).toBe(true)
    const controls = within(completion)
    expect(controls.getByRole('complementary', { name: '零下温度示例' })).toHaveTextContent(
      '比较 −2°C 和 −9°C，两种实现都会选出 −2°C。'
    )
    expect(controls.queryByRole('checkbox')).not.toBeInTheDocument()
    await waitFor(() => expect(controls.getByText('每七天提醒一次')).toBeVisible())
    expect(controls.getByRole('button', { name: '迁移后 · RISC-V' })).toHaveAttribute('aria-pressed', 'true')
    expect(controls.getByRole('mark')).toHaveTextContent(/^max$/)
    await actor.click(controls.getByRole('button', { name: '迁移前 · x86' }))
    expect(controls.getByRole('mark')).toHaveTextContent('cmovl')
    expect(onCreate).not.toHaveBeenCalled()
    await clickButton(actor, '返回项目列表')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await clickButton(actor, '+ 新建')
    expect(onCreate).toHaveBeenCalledOnce()
  })

  it.each(['创建并进入工作台', '创建并导入源码'])(
    '点击新建可进入示例表单，%s 仅推进导览',
    async (action) => {
      const actor = userEvent.setup()
      const onCreate = vi.fn()
      showActions('example-' + action, onCreate)
      await beginTour(actor)
      await clickButton(actor, '+ 新建')
      const dialog = await screen.findByRole('dialog', { name: /新建项目/ })
      await actor.click(within(dialog).getByRole('button', { name: action }))
      expect(await screen.findByText('点击「源码管理」节点')).toBeVisible()
      expect(onCreate).not.toHaveBeenCalled()
    }
  )

  it('首页高亮把 Tab 留在引导内，按 Esc 退出后回到新建入口', async () => {
    const actor = userEvent.setup()
    showActions('keyboard-navigation')
    await beginTour(actor)
    await waitFor(() => expect(screen.getByRole('button', { name: '退出引导' })).toHaveFocus())
    await actor.keyboard('{Shift>}{Tab}{/Shift}')
    expect(screen.getByRole('button', { name: '进入源码管理' })).toHaveFocus()
    await actor.keyboard('{Escape}')
    await waitFor(() => expect(screen.getByRole('button', { name: '+ 新建' })).toHaveFocus())
    expect(screen.queryByRole('group', { name: '新建项目导览' })).not.toBeInTheDocument()
  })

  it('只切换标准阶段，每个阶段自动依次高亮操作并停在结果上', async () => {
    const onCreate = vi.fn()
    showActions('auto-play', onCreate)
    const start = await screen.findByRole('button', { name: '开始导览' })
    const tick = async (duration = demoPauseMs) => {
      await act(async () => {
        await vi.advanceTimersByTimeAsync(duration)
      })
    }
    const click = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
    const target = () => document.querySelector('[data-tour-action]')
    try {
      fireEvent.click(start)
      const projectCue = screen.getByText('自动演示 · 5 秒后展示').parentElement!
      expect(within(projectCue).getByText('项目配置')).toBeVisible()
      await screen.findByText('填写项目基本信息', {}, { timeout: demoPauseMs + 3000 })
      const form = within(screen.getByRole('dialog', { name: /新建项目/ }))
      expect(form.getByRole('textbox', { name: '项目名称' })).toHaveValue('气象站最高温度')
      expect(form.getByLabelText('项目描述')).toBeInTheDocument()
      expect(form.getByRole('combobox', { name: '源架构' })).toBeInTheDocument()
      expect(form.getByRole('combobox', { name: '目标架构' })).toBeInTheDocument()
      expect(form.getByRole('button', { name: '创建并进入工作台' })).toBeVisible()
      expect(form.getByRole('button', { name: '创建并导入源码' })).toBeVisible()
      await screen.findByText('确认迁移方向后，从这里继续导入源码。', {}, { timeout: demoPauseMs + 3000 })
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] })
      click('进入源码管理')
      expect(screen.getByText('点击「源码管理」节点')).toBeVisible()
      expect(target()).toBeNull()
      expect(screen.getByRole('button', { name: '上一帧' })).toBeDisabled()
      await tick(demoPauseMs - 700)
      expect(screen.getByText('自动演示 · 1 秒后展示')).toBeVisible()
      click('暂停播放')
      await tick(demoPauseMs * 3)
      expect(target()).toBeNull()
      expect(screen.getByText('已暂停 · 剩余 1 秒')).toBeVisible()
      click('继续播放')
      expect(screen.getByText('自动演示 · 1 秒后展示')).toBeVisible()
      await tick(699)
      expect(target()).toBeNull()
      await tick(1)
      expect(target()).toHaveTextContent('上传源码')
      click('上一帧')
      expect(screen.getByText('已暂停 · 剩余 5 秒')).toBeVisible()
      click('下一帧')
      await tick(demoPauseMs * 2)
      expect(target()).toHaveTextContent('上传源码')
      click('上一帧')
      expect(target()).toBeNull()
      await tick(demoPauseMs * 2)
      expect(target()).toBeNull()
      click('继续播放')
      await tick()
      expect(target()).toHaveTextContent('上传源码')
      expect(screen.getByRole('radio', { name: '上传 ZIP' })).toBeChecked()
      expect(screen.getByText('weather-station.zip')).toBeVisible()
      await tick()
      expect(target()).toHaveTextContent('当前分析基线')
      expect(screen.getByRole('region', { name: '基线源码' })).toHaveTextContent('cmovl eax, esi')
      expect(screen.getByRole('region', { name: '版本历史' })).toHaveTextContent('b7a2e94')
      click('进入知识库扫描')
      expect(screen.getByText('点击「知识库扫描」节点')).toBeVisible()
      expect(target()).toBeNull()
      await tick()
      expect(target()).toHaveTextContent('新建扫描')
      const scanCue = screen.getByText('自动演示 · 5 秒后展示').parentElement!
      expect(within(scanCue).getByText('开始扫描')).toBeVisible()
      await tick(demoPauseMs - 1)
      expect(target()).toHaveTextContent('新建扫描')
      const scanAnchor = document.querySelector('.ant-tour-target-placeholder')
      expect(scanAnchor).toBeInTheDocument()
      await tick(1)
      expect(target()).toHaveTextContent('开始扫描')
      expect(screen.getByRole('textbox', { name: '扫描范围' })).toHaveValue('src/weather')
      expect(scanAnchor).not.toBeInTheDocument()
      expect(document.querySelector('.ant-tour-target-placeholder')).toBeInTheDocument()
      const resultCue = screen.getByText('自动演示 · 5 秒后展示').parentElement!
      expect(within(resultCue).getByText('扫描结果')).toBeVisible()
      await tick()
      const result = screen.getByRole('region', { name: '扫描结果' })
      expect(within(result).getByRole('row', { name: /max_temp\.S/ })).toBe(target())
      expect(screen.queryByText(/自动演示 ·/)).not.toBeInTheDocument()
      expect(screen.getByText('本阶段演示完毕')).toBeVisible()
      expect(screen.getByText('点「进入结果评估」继续')).toBeVisible()
      expect(target()).toHaveTextContent('src/weather/max_temp.S')
      expect(within(result).getByRole('cell', { name: '42' })).toBeVisible()
      expect(screen.getByRole('button', { name: '下一帧' })).toBeDisabled()
      click('上一帧')
      expect(target()).toHaveTextContent('开始扫描')
      click('下一帧')
      await tick(demoPauseMs * 4)
      expect(within(result).getByRole('row', { name: /max_temp\.S/ })).toBe(target())
      click('进入结果评估')
      expect(screen.getByText('点击「结果评估」节点')).toBeVisible()
      expect(target()).toBeNull()
      expect(screen.getByRole('button', { name: '暂停播放' })).toBeVisible()
      await tick()
      expect(target()).toHaveTextContent('生成评估报告')
      await tick()
      expect(target()).toHaveTextContent('cmovl')
      expect(screen.getByRole('button', { name: '设为待修复' })).toBeVisible()
      await tick()
      expect(target()).toHaveTextContent('待修复')
      expect(screen.getByLabelText('源码证据')).toHaveTextContent('cmovl')
      click('进入迁移修复')
      expect(screen.getByText('点击「迁移修复」节点')).toBeVisible()
      expect(target()).toBeNull()
      await tick()
      expect(target()).toHaveTextContent('发起迁移')
      await tick()
      expect(target()).toHaveTextContent('src/weather/max_temp.S')
      expect(
        within(target() as HTMLElement).getByRole('region', { name: '单列代码差异' })
      ).toBeVisible()
      expect(screen.getByText('看完改动后，点「完成引导」')).toBeVisible()
      expect(screen.queryByText('前往模型配置')).toBeNull()
      click('完成引导')
      expect(screen.queryByRole('button', { name: '新建项目' })).not.toBeInTheDocument()
      const completion = screen.getByRole('dialog', { name: '最高温仍是 23°C' })
      expect(within(completion).queryByRole('checkbox')).not.toBeInTheDocument()
      click('返回项目列表')
      expect(onCreate).not.toHaveBeenCalled()
    } finally {
      vi.useRealTimers()
    }
  })

  it('播放中也可回到上一阶段并重新演示，退出即停止', async () => {
    showActions('interrupt-demo')
    const start = await screen.findByRole('button', { name: '开始导览' })
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] })
    try {
      fireEvent.click(start)
      const click = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
      click('进入源码管理')
      click('进入知识库扫描')
      await act(async () => {
        await vi.advanceTimersByTimeAsync(demoPauseMs / 2)
      })
      click('暂停播放')
      click('上一步')
      expect(screen.getByRole('button', { name: '暂停播放' })).toBeVisible()
      await act(async () => {
        await vi.advanceTimersByTimeAsync(demoPauseMs / 2)
      })
      expect(screen.getByText('点击「源码管理」节点')).toBeVisible()
      click('下一帧')
      await act(async () => {
        await vi.advanceTimersByTimeAsync(demoPauseMs - 1)
      })
      expect(screen.getByRole('button', { name: '上传源码' })).toHaveAttribute('data-tour-action')
      await act(async () => {
        await vi.advanceTimersByTimeAsync(1)
      })
      expect(document.querySelector('[data-tour-action]')).toHaveTextContent('当前分析基线')
      click('进入知识库扫描')
      click('kb')
      expect(screen.getByRole('button', { name: '新建扫描' })).toHaveAttribute('data-tour-action')
      click('退出引导')
      await act(async () => {
        await vi.advanceTimersByTimeAsync(demoPauseMs * 3)
      })
      expect(screen.queryByRole('group', { name: '知识库扫描导览' })).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: '+ 新建' })).toBeVisible()
    } finally {
      vi.useRealTimers()
    }
  })
})
