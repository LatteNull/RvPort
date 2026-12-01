import { beforeEach, expect, it, vi } from 'vitest'

const request = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('../request', () => ({ default: request }))

import {
  createProjectAiMigration,
  getAiMigrationArtifactContent,
  getAiMigrationArtifactDownloadUrl,
  getAiMigrationHistory,
  getAiMigrationRepoFile,
  rollbackAiMigration
} from './ai-migration'

beforeEach(() => vi.clearAllMocks())

it('leaves authoritative report selection to the backend', () => {
  createProjectAiMigration('project')
  expect(request.post).toHaveBeenCalledWith(
    '/projects/project/ai-migrations',
    {},
    { suppressErrorToast: true }
  )
})

it('sends the confirmed fix-list identity when launching from a confirmation', () => {
  createProjectAiMigration('project', 'confirmed-1')
  expect(request.post).toHaveBeenCalledWith(
    '/projects/project/ai-migrations',
    { confirmationId: 'confirmed-1' },
    { suppressErrorToast: true }
  )
})

it('reads history and an exact file revision with cancellation', () => {
  const signal = new AbortController().signal
  getAiMigrationHistory('run', signal)
  getAiMigrationRepoFile('run', 'source/目录/a b.c', 'commit', signal)
  expect(request.get).toHaveBeenCalledWith('/ai-migrations/run/history', {
    signal,
    suppressErrorToast: true
  })
  expect(request.get).toHaveBeenCalledWith('/ai-migrations/run/repo-file', {
    params: { path: 'source/目录/a b.c', ref: 'commit' },
    signal,
    suppressErrorToast: true
  })
})

it('reads the requested artifact version', () => {
  getAiMigrationArtifactContent('run', 'diff', 3)
  expect(request.get).toHaveBeenCalledWith('/ai-migrations/run/artifacts/diff', {
    params: { artifactVersion: 3 },
    suppressErrorToast: true
  })
})

it.each(['diff', 'result', 'source', 'patch-series'] as const)(
  'downloads %s through the authenticated API route',
  (kind) => {
    expect(getAiMigrationArtifactDownloadUrl('run', kind, 3)).toBe(
      `/api/ai-migrations/run/artifacts/${kind}/download?artifactVersion=3`
    )
  }
)

it.each(['working-tree', 'commit', 'hard'] as const)(
  'passes %s rollback without inventing a result',
  (target) => {
    const body = target === 'working-tree' ? { target } : { target, commitHash: 'abc' }
    rollbackAiMigration('run', body)
    expect(request.post).toHaveBeenCalledWith('/ai-migrations/run/rollback', body, {
      suppressErrorToast: true
    })
  }
)
