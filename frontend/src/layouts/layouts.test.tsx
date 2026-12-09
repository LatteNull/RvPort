import { MemoryRouter, Route, Routes } from 'react-router'
import { render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/api/auth', () => ({ logout: vi.fn() }))

import { resetAuthStoreForTests, useAuthStore } from '@/store/authStore'

import AdminLayout from './AdminLayout'
import MainLayout from './MainLayout'

beforeEach(() => {
  useAuthStore.getState().setUser({
    id: 'layout-user',
    username: 'demo',
    displayName: null,
    email: null,
    isSuperAdmin: true,
    mustChangePassword: false,
    status: 'ACTIVE',
    lastLoginAt: null,
    createdAt: '',
    updatedAt: null
  })
})
afterEach(resetAuthStoreForTests)

function renderLayout(layout: React.ReactNode, path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route element={layout}>
          <Route path={path} element={<h2>路由正文</h2>} />
        </Route>
      </Routes>
    </MemoryRouter>
  )
}

describe('主布局', () => {
  it('provides one keyboard-addressable main-content landmark', async () => {
    renderLayout(<MainLayout />, '/home')

    const skipLink = screen.getByRole('link', { name: '跳至主内容' })
    const main = screen.getByRole('main')

    expect(skipLink).toHaveAttribute('href', '#main-content')
    expect(main).toHaveAttribute('id', 'main-content')
    expect(main).toHaveAttribute('tabindex', '-1')
    expect(screen.getAllByRole('main')).toHaveLength(1)
    expect(screen.getByRole('heading', { name: '路由正文' })).toBeInTheDocument()
  })
})

describe('管理布局', () => {
  it('复用主布局页头和主内容区域', () => {
    render(
      <MemoryRouter initialEntries={['/admin/users']}>
        <Routes>
          <Route element={<MainLayout />}>
            <Route element={<AdminLayout />}>
              <Route path="/admin/users" element={<h2>路由正文</h2>} />
            </Route>
          </Route>
        </Routes>
      </MemoryRouter>
    )

    expect(screen.getByRole('banner')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'RvPort，返回项目列表' })).toHaveAttribute(
      'href',
      '/home'
    )
    expect(screen.getAllByRole('main')).toHaveLength(1)
    expect(screen.getByRole('navigation', { name: '管理中心' })).toBeInTheDocument()
    expect(screen.queryByText('超级管理员')).not.toBeInTheDocument()
  })
})

describe('主布局品牌入口', () => {
  it('点击 Logo 返回项目列表', () => {
    renderLayout(<MainLayout />, '/home')

    expect(screen.getByRole('link', { name: 'RvPort，返回项目列表' })).toHaveAttribute(
      'href',
      '/home'
    )
  })
})

describe('主布局内容宽度', () => {
  it.each(['/home', '/settings/profile', '/admin/users', '/projects/project-1/workflow'])(
    '在 %s 保持页头和内容容器同宽',
    (path) => {
      renderLayout(<MainLayout />, path)

      expect(screen.getByRole('banner').firstElementChild).toHaveAttribute(
        'data-layout-width',
        'workspace'
      )
      expect(screen.getByRole('main').firstElementChild).toHaveAttribute(
        'data-layout-width',
        'workspace'
      )
    }
  )
})
