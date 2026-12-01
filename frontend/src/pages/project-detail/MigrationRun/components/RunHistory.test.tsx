import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'

import { renderWithQueryClient } from '@/test/test-utils'

import { makeMigrationRun } from '../testFixtures'
import RunHistory from './RunHistory'

const api = vi.hoisted(() => ({ history: vi.fn(), file: vi.fn(), rollback: vi.fn() }))
vi.mock('@/api/project/ai-migration', () => ({
  getAiMigrationHistory: api.history,
  getAiMigrationRepoFile: api.file,
  rollbackAiMigration: api.rollback
}))
const entries = [
  {
    hash: 'head',
    shortHash: 'head',
    label: '运行成功',
    structured: true,
    current: true,
    time: '2026-11-30T09:00:00+08:00'
  },
  {
    hash: 'base',
    shortHash: 'base',
    label: '基线初始化',
    structured: true,
    current: false,
    time: '2026-11-30T08:00:00+08:00'
  }
]

beforeEach(() => {
  vi.resetAllMocks()
  api.history.mockResolvedValue(entries)
  api.file.mockResolvedValue('int main() {}')
  api.rollback.mockResolvedValue({ head: 'new-head', artifactTypes: [] })
})

function render(status: 'SUCCEEDED' | 'RUNNING' = 'SUCCEEDED', path = 'src/a.c') {
  return renderWithQueryClient(
    <RunHistory projectId="project-1" run={makeMigrationRun({ status })} initialPath={path} />
  )
}

it('reads a selected source version and blocks unsafe paths', async () => {
  render('SUCCEEDED', '../secret')
  await userEvent.click(await screen.findByRole('combobox', { name: '历史提交' }))
  await userEvent.click(await screen.findByText('base · 基线初始化'))
  const reveal = await screen.findByRole('button', { name: '查看该版本文件' })
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  expect(api.file).not.toHaveBeenCalled()
  await userEvent.click(reveal)
  expect(await screen.findByText('请输入源码内的相对路径。')).toBeInTheDocument()
  expect(api.file).not.toHaveBeenCalled()
  const path = screen.getByLabelText('源码相对路径')
  await userEvent.clear(path)
  await userEvent.type(path, 'src/a.c')
  expect(await screen.findByText('int main() {}')).toBeInTheDocument()
  expect(api.file).toHaveBeenLastCalledWith(
    'run-1',
    'source/src/a.c',
    'base',
    expect.any(AbortSignal)
  )
})

it('requires confirmation, sends the selected commit and refreshes after rollback', async () => {
  render()
  await userEvent.click(await screen.findByRole('combobox', { name: '历史提交' }))
  await userEvent.click(await screen.findByText('base · 基线初始化'))
  await userEvent.click(screen.getByRole('button', { name: '回滚版本' }))
  expect(api.rollback).not.toHaveBeenCalled()
  expect(screen.getByRole('dialog')).toBeInTheDocument()
  expect(screen.getByText('所选提交：')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '确认回滚' }))
  await waitFor(() =>
    expect(api.rollback).toHaveBeenCalledExactlyOnceWith('run-1', {
      target: 'hard',
      commitHash: 'base'
    })
  )
  expect(await screen.findByText('回滚请求已完成，版本与产物已重新读取。')).toBeVisible()
  expect(api.history.mock.calls.length).toBeGreaterThan(1)
})

it('shows service failure without claiming success', async () => {
  api.rollback.mockRejectedValue(new Error('failed'))
  render()
  await userEvent.click(await screen.findByRole('button', { name: '回滚版本' }))
  expect(screen.getByRole('radio', { name: '恢复所选提交' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '确认回滚' })).toBeDisabled()
  await userEvent.click(screen.getByRole('radio', { name: '丢弃未提交修改' }))
  await userEvent.click(screen.getByRole('button', { name: '确认回滚' }))
  expect(
    await screen.findByText('回滚未完成，请刷新历史并核对当前版本后重试。')
  ).toBeInTheDocument()
  expect(screen.queryByText('回滚请求已完成，版本与产物已重新读取。')).not.toBeInTheDocument()
})

it('keeps running migrations read-only and explains unavailable legacy repositories', async () => {
  api.history.mockRejectedValue(new Error('no repo'))
  render('RUNNING')
  expect(await screen.findByText('版本历史不可用，旧运行可能未保留 Git 仓库。')).toBeVisible()
  expect(screen.queryByRole('button', { name: '回滚版本' })).not.toBeInTheDocument()
})

it.each(['/etc/passwd', '\\etc\\passwd', 'C:\\secret', 'src//main.c', 'src/../main.c'])(
  'does not read an unsafe path %s',
  async (path) => {
    render('SUCCEEDED', path)
    await userEvent.click(await screen.findByRole('combobox', { name: '历史提交' }))
    await userEvent.click(await screen.findByText('base · 基线初始化'))
    await userEvent.click(await screen.findByRole('button', { name: '查看该版本文件' }))
    expect(await screen.findByText('请输入源码内的相对路径。')).toBeInTheDocument()
    expect(api.file).not.toHaveBeenCalled()
  }
)
