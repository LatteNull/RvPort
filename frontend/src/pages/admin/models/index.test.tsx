import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it, vi } from 'vitest'

import {
  createModelProfile,
  getAgentRuntimes,
  getModelProfiles,
  getModelStageAssignments,
  updateModelStageAssignments
} from '@/api/admin/models'
import {
  createAgentRuntime,
  createModelProfile as createProfileFixture
} from '@/test/model-profile-fixtures'
import { renderWithStrictQueryClient as renderWithQueryClient } from '@/test/strict-mode-utils'
import type { ModelProfile, ModelStageAssignment } from '@/types/admin/models'

import AdminModelsPage from './index'

vi.mock('@/api/admin/models', () => ({
  createModelProfile: vi.fn(),
  deleteModelProfile: vi.fn(),
  getAgentRuntimes: vi.fn(),
  getModelProfileAgentTestRun: vi.fn(),
  getModelProfiles: vi.fn(),
  getModelStageAssignments: vi.fn(),
  testModelProfileAgents: vi.fn(),
  testModelProfileConnectivity: vi.fn(),
  updateModelProfile: vi.fn(),
  updateModelStageAssignments: vi.fn()
}))

it('keeps model creation owned by its editor and refreshes the table and bindings after saving', async () => {
  const user = userEvent.setup()
  vi.mocked(getModelProfiles).mockResolvedValue({
    items: [],
    total: 0,
    page: 1,
    pageSize: 20,
    hasMore: false
  })
  vi.mocked(getModelStageAssignments).mockResolvedValue([])
  vi.mocked(getAgentRuntimes).mockResolvedValue([])
  let finish!: (value: ModelProfile) => void
  vi.mocked(createModelProfile).mockImplementation(
    () =>
      new Promise((resolve) => {
        finish = resolve
      })
  )
  renderWithQueryClient(<AdminModelsPage />)
  await screen.findByRole('heading', { name: '测试结果比较' })
  await user.click(screen.getByRole('button', { name: /新增 Profile/ }))
  const dialog = await screen.findByRole('dialog')
  await user.type(within(dialog).getByLabelText('Profile 名称'), 'isolated-profile')
  await user.type(within(dialog).getByLabelText('模型 API 地址'), 'https://example.invalid/v1')
  await user.type(within(dialog).getByLabelText('模型名称'), 'test-model')
  await user.type(within(dialog).getByLabelText('API Key'), 'fake-key')
  await user.click(within(dialog).getByRole('button', { name: '保存配置' }))
  await waitFor(() => expect(createModelProfile).toHaveBeenCalledOnce())
  expect(within(dialog).getByLabelText('Profile 名称')).toBeDisabled()
  expect(within(dialog).getByRole('button', { name: /取\s*消/ })).toBeDisabled()
  finish({ id: 'created' } as ModelProfile)
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  await waitFor(() => expect(getModelStageAssignments).toHaveBeenCalledTimes(2))
  expect(vi.mocked(getModelProfiles).mock.calls.length).toBeGreaterThanOrEqual(4)
})

it('saves the AI migration binding to the server and keeps the chosen values if saving fails', async () => {
  const user = userEvent.setup()
  const profile = createProfileFixture({
    name: '迁移模型',
    wireApi: 'CHAT',
    lastConnectivityStatus: 'SUCCESS'
  })
  const runtime = createAgentRuntime()
  let assignments: ModelStageAssignment[] = []
  vi.mocked(getAgentRuntimes).mockResolvedValue([runtime])
  vi.mocked(getModelProfiles).mockResolvedValue({
    items: [profile],
    total: 1,
    page: 1,
    pageSize: 20,
    hasMore: false
  })
  vi.mocked(getModelStageAssignments).mockImplementation(async () => assignments)
  vi.mocked(updateModelStageAssignments)
    .mockRejectedValueOnce(new Error('绑定保存失败'))
    .mockImplementation(async () => {
      assignments = [
        {
          stage: 'AI_MIGRATION',
          modelProfileId: profile.id,
          modelProfile: profile,
          agentRuntimeId: runtime.id,
          agentRuntime: runtime,
          updatedAt: null
        }
      ]
      return assignments
    })

  renderWithQueryClient(<AdminModelsPage />)
  const section = within(await screen.findByRole('region', { name: 'AI 迁移流程' }))
  expect(section.getByText('未绑定模型 Profile')).toBeInTheDocument()
  await user.click(section.getByRole('button', { name: /立即配置/ }))
  const [profileSelect, runtimeSelect] = section.getAllByRole('combobox')
  await user.click(profileSelect)
  await user.click(await screen.findByText(`${profile.name} · ${profile.model}`))
  await user.click(runtimeSelect)
  await user.click(await screen.findByText(`${runtime.name} · ${runtime.agentType}`))
  const save = section.getByRole('button', { name: /保\s*存/ })
  await user.click(save)
  await waitFor(() => expect(updateModelStageAssignments).toHaveBeenCalledOnce())
  expect(updateModelStageAssignments).toHaveBeenCalledWith('AI_MIGRATION', profile.id, runtime.id)
  await waitFor(() => expect(save).toBeEnabled())
  expect(section.getByText('未绑定模型 Profile')).toBeInTheDocument()
  expect(section.getByText(`${profile.name} · ${profile.model}`)).toBeInTheDocument()

  await user.click(save)
  expect(await section.findByText('AI 迁移流程模型已绑定')).toBeInTheDocument()
  expect(updateModelStageAssignments).toHaveBeenCalledTimes(2)
})
