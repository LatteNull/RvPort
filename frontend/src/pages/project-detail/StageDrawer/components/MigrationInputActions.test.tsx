import { screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

import { renderWithQueryClient } from '@/test/test-utils'

import {
  MigrationInputActions,
  MigrationInputDetailFooter,
  MigrationInputStatusTag
} from './MigrationInputActions'

const { updateProjectMigrationInput, importProjectMigrationInputs } = vi.hoisted(() => ({
  importProjectMigrationInputs: vi.fn(),
  updateProjectMigrationInput: vi.fn()
}))

vi.mock('@/api/project/migration-input', () => ({
  importProjectMigrationInputs,
  updateProjectMigrationInput
}))

const props = {
  projectId: 'project-1',
  sourceRefId: 'finding-1',
  sourceRevisionId: 'source-1',
  sourceType: 'KB_FINDING' as const
}

describe('report review links on source stages', () => {
  it('links a source row to the current report without importing or updating it', () => {
    renderWithQueryClient(<MigrationInputActions {...props} />)
    expect(screen.getByRole('link', { name: '前往结果评估复核' })).toHaveAttribute(
      'href',
      '/projects/project-1/workflow/report'
    )
    expect(importProjectMigrationInputs).not.toHaveBeenCalled()
    expect(updateProjectMigrationInput).not.toHaveBeenCalled()
  })

  it('keeps the detail footer read-only and marks legacy status as historical', () => {
    renderWithQueryClient(
      <MigrationInputDetailFooter {...props} status="CONFIRMED" pendingVerification />
    )
    expect(screen.getByText('历史纳入状态')).toBeInTheDocument()
    expect(screen.getByText('待核实')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '前往结果评估复核' })).toHaveAttribute(
      'href',
      '/projects/project-1/workflow/report'
    )
    expect(updateProjectMigrationInput).not.toHaveBeenCalled()
  })

  it('does not present a missing legacy status as current report inclusion', () => {
    renderWithQueryClient(<MigrationInputStatusTag status={null} />)
    expect(screen.getByText('报告中复核')).toBeInTheDocument()
    expect(screen.queryByText('已纳入报告')).not.toBeInTheDocument()
  })
})
