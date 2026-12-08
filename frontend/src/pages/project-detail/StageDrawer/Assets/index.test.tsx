import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import StageRefreshButton, { type StageRefreshAction } from '../components/StageRefreshButton'
import Assets from '.'
import { uninitializedWorkspace } from './workspace.fixtures'

const { drawer, useAssetsDrawer } = vi.hoisted(() => {
  const state = {
    artifact: undefined,
    workspace: undefined,
    gitForm: {},
    uploadForm: {},
    canImport: false,
    isImportPending: false,
    isEditing: false,
    isFetching: false,
    isLoading: false,
    isError: false,
    isUploading: false,
    isUpdatingGit: false,
    lockedSourceMode: null as string | null,
    sourceTask: undefined,
    view: 'git',
    refetch: vi.fn(),
    resetSourceInput: vi.fn(),
    handleGitUpdate: vi.fn(),
    handleUpload: vi.fn(),
    setSourceMode: vi.fn(),
    startSourceUpdate: vi.fn()
  }
  return { drawer: state, useAssetsDrawer: vi.fn(() => state) }
})

vi.mock('./useAssetsDrawer', () => ({ useAssetsDrawer }))
vi.mock('./components/SourceWorkspacePanel', () => ({
  SourceWorkspacePanel: ({
    children,
    importAction
  }: {
    children: React.ReactNode
    importAction?: React.ReactNode
  }) => (
    <>
      {importAction}
      {children}
    </>
  )
}))
vi.mock('../components/StageSurface', () => ({
  default: ({
    afterOpenChange,
    children,
    refresh,
    loading,
    onClose,
    size,
    title
  }: {
    afterOpenChange?: (open: boolean) => void
    children: React.ReactNode
    refresh?: StageRefreshAction
    size?: string
    loading: boolean
    onClose: () => void
    title: React.ReactNode
  }) => (
    <section aria-label="源码管理" data-loading={loading} data-width={size}>
      {title}
      {refresh ? <StageRefreshButton {...refresh} /> : null}
      {children}
      <button onClick={() => afterOpenChange?.(false)}>关闭后</button>
      <button onClick={onClose}>关闭</button>
    </section>
  )
}))
vi.mock('./components/content', () => ({
  AssetsOverview: ({
    isSaving,
    sourceModeLocked
  }: {
    isSaving: boolean
    sourceModeLocked: boolean
  }) => (
    <div
      data-testid="assets-overview"
      data-saving={isSaving}
      data-mode-locked={sourceModeLocked}
    ></div>
  )
}))

const stage = {
  id: 'assets',
  order: 2,
  title: '源码',
  subtitle: '当前源码',
  status: 'pending' as const
}

beforeEach(() => {
  vi.clearAllMocks()
  Object.assign(drawer, {
    workspace: undefined,
    canImport: false,
    isImportPending: false,
    isEditing: false,
    isFetching: false,
    isLoading: false,
    isError: false,
    isUploading: false,
    isUpdatingGit: false,
    lockedSourceMode: null,
    view: 'git'
  })
})

describe('source stage composition', () => {
  it('shows loading without editable source content and resets after closing', async () => {
    const user = userEvent.setup()
    drawer.isLoading = true
    const onClose = vi.fn()
    render(<Assets projectId="project-1" stage={stage} visible onClose={onClose} />)
    expect(screen.getByRole('region', { name: '源码管理' })).toHaveAttribute('data-loading', 'true')
    expect(screen.queryByTestId('assets-overview')).not.toBeInTheDocument()
    expect(useAssetsDrawer).toHaveBeenCalledWith('project-1', true, undefined)
    await user.click(screen.getByRole('button', { name: '关闭后' }))
    expect(drawer.resetSourceInput).toHaveBeenCalledOnce()
    await user.click(screen.getByRole('button', { name: /^关闭$/ }))
    expect(onClose).toHaveBeenCalledOnce()
  })

  it('offers retry when the source request fails', async () => {
    const user = userEvent.setup()
    drawer.isError = true
    render(<Assets stage={stage} visible onClose={vi.fn()} />)
    expect(screen.getByText('源码制品详情加载失败')).toBeInTheDocument()
    expect(screen.queryByTestId('assets-overview')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /重\s*试/ }))
    expect(drawer.refetch).toHaveBeenCalledOnce()
  })

  it('passes source editing and saving state to the overview and refreshes it', async () => {
    const user = userEvent.setup()
    const onDirtyChange = vi.fn()
    Object.assign(drawer, {
      isFetching: true,
      isUploading: true,
      canImport: true,
      isImportPending: true,
      lockedSourceMode: 'git',
      workspace: { ...uninitializedWorkspace, state: 'READY' }
    })
    const view = render(
      <Assets
        projectId="project-1"
        stage={stage}
        visible
        onClose={vi.fn()}
        onDirtyChange={onDirtyChange}
      />
    )
    expect(useAssetsDrawer).toHaveBeenCalledWith('project-1', true, onDirtyChange)
    expect(screen.getByTestId('assets-overview')).toHaveAttribute('data-saving', 'true')
    expect(screen.getByTestId('assets-overview')).toHaveAttribute('data-mode-locked', 'true')
    expect(screen.getByRole('button', { name: '刷新' })).toHaveClass('ant-btn-loading')
    expect(screen.getByRole('button', { name: '新增源码版本' })).toBeDisabled()
    drawer.isFetching = false
    drawer.isUploading = false
    drawer.isImportPending = false
    view.rerender(
      <Assets
        projectId="project-1"
        stage={stage}
        visible
        onClose={vi.fn()}
        onDirtyChange={onDirtyChange}
      />
    )
    await user.click(screen.getByRole('button', { name: '新增源码版本' }))
    expect(drawer.startSourceUpdate).toHaveBeenCalledOnce()
    await user.click(screen.getByRole('button', { name: '刷新' }))
    expect(drawer.refetch).toHaveBeenCalledOnce()
  })
})

it('changes width only when switching between the workspace and the import form', () => {
  Object.assign(drawer, { workspace: { ...uninitializedWorkspace, state: 'READY' } })
  const props = { projectId: 'project-1', stage, visible: true, onClose: vi.fn() }
  const view = render(<Assets {...props} />)
  const surface = screen.getByRole('region', { name: '源码管理' })
  expect(surface).toHaveAttribute('data-width', 'min(100vw, 1440px)')
  drawer.isEditing = true
  view.rerender(<Assets {...props} />)
  expect(surface).toHaveAttribute('data-width', 'min(100vw, 1040px)')
  drawer.isFetching = true
  view.rerender(<Assets {...props} />)
  expect(surface).toHaveAttribute('data-width', 'min(100vw, 1040px)')
})
