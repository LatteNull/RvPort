import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'

import type { ProjectRuntimeEnvironments, ProjectRuntimeEnvironmentSummary } from '@/types/project'

import SelectionSummary from './SelectionSummary'

const environments: ProjectRuntimeEnvironments = {
  projectId: 'project-1',
  version: 1,
  ready: false,
  missing: [],
  sourceEnvironment: null,
  targetEnvironment: null,
  updatedBy: null,
  updatedAt: null
}
const source: ProjectRuntimeEnvironmentSummary = {
  id: 'x86',
  name: '构建机',
  role: 'SOURCE',
  architecture: 'x86_64',
  enabled: true,
  configVersion: 1,
  connectionStatus: 'SUCCESS'
}
const target: ProjectRuntimeEnvironmentSummary = {
  ...source,
  id: 'rv',
  name: '验证机',
  role: 'TARGET',
  architecture: 'riscv64'
}

it('guides selection and keeps the identity of a selected environment visible', () => {
  const { rerender } = render(<SelectionSummary environments={environments} />)
  expect(screen.getByRole('heading', { name: '待选择当前运行环境' })).toBeVisible()
  expect(screen.queryByText('待配置')).not.toBeInTheDocument()
  rerender(<SelectionSummary environments={{ ...environments, sourceEnvironment: source }} />)
  expect(screen.getByRole('heading', { name: '待选择 RISC-V 目标环境' })).toBeVisible()
  expect(screen.getByText(/当前源环境：构建机/)).toBeVisible()
  rerender(<SelectionSummary environments={{ ...environments, targetEnvironment: target }} />)
  expect(screen.getByRole('heading', { name: '待选择 x86 源环境' })).toBeVisible()
  expect(screen.getByText(/当前目标环境：验证机/)).toBeVisible()
  rerender(
    <SelectionSummary
      environments={{ ...environments, sourceEnvironment: source, targetEnvironment: target }}
    />
  )
  expect(screen.getByRole('heading', { name: '当前运行环境' })).toBeVisible()
  expect(screen.getByText('构建机')).toBeVisible()
  expect(screen.getByText('验证机')).toBeVisible()
})
