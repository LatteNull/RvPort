import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Form } from 'antd'
import { describe, expect, it } from 'vitest'

import { ScanConfig } from './ScanConfig'

describe('knowledge-base scan configuration gates', () => {
  it('allows a basic scan and explains how the server automatically matches build evidence', () => {
    const view = render(
      <Form initialValues={{ useX86Build: true }}>
        <ScanConfig sourceReady />
      </Form>
    )
    expect(screen.getByText(/可以直接进行基础扫描/)).toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByText(/请先完成当前源码的 x86 构建/)).not.toBeInTheDocument()

    view.rerender(
      <Form initialValues={{ useX86Build: true }}>
        <ScanConfig availableBuildId="build-1" sourceReady />
      </Form>
    )
    expect(screen.getByText(/服务端会自动检查编译数据库/)).toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  })

  it('lets the user switch the build choice in the development preview', async () => {
    render(
      <Form initialValues={{ useX86Build: true }}>
        <ScanConfig availableBuildId="build-1" preview sourceReady />
      </Form>
    )
    expect(screen.getByText(/模拟扫描默认使用当前构建/)).toBeInTheDocument()
    const checkbox = screen.getByRole('checkbox', { name: /使用当前 x86 构建/ })
    expect(checkbox).toBeChecked()
    await userEvent.click(checkbox)
    expect(checkbox).not.toBeChecked()
  })

  it('requires current source without adding an x86 build gate', () => {
    const view = render(
      <Form>
        <ScanConfig sourceReady />
      </Form>
    )
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    view.rerender(
      <Form>
        <ScanConfig sourceReady={false} />
      </Form>
    )
    expect(screen.getByText(/当前没有可用源码版本/)).toBeInTheDocument()
    expect(screen.queryByText(/可以直接进行基础扫描/)).not.toBeInTheDocument()
  })
})
