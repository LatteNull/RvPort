import { MemoryRouter, Route, Routes } from 'react-router'
import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'

import SettingsLayout from '.'

it('opens the same model page from the personal settings tab', () => {
  render(
    <MemoryRouter initialEntries={['/settings/profile']}>
      <Routes>
        <Route element={<SettingsLayout />} path="/settings">
          <Route element={<h2>资料页面</h2>} path="profile" />
          <Route element={<h2>模型页面</h2>} path="models" />
        </Route>
      </Routes>
    </MemoryRouter>
  )

  fireEvent.click(screen.getByRole('tab', { name: '模型配置' }))
  expect(screen.getByRole('heading', { name: '模型页面' })).toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: '个人设置' })).not.toBeInTheDocument()
})
