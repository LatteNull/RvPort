import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  confirmSourceBaseline,
  getSourceAnalysisChain,
  getSourceDiffContent,
  initializeSourceWorkspace,
  listSourceCommits,
  listSourceDiffFiles
} from './source-workspace'

const { get, post } = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('../request', () => ({ default: { get, post } }))

const url = '/projects/project-1/source-workspace'
const pair = { baseCommit: 'a'.repeat(40), targetCommit: 'b'.repeat(40) }

beforeEach(() => {
  vi.resetAllMocks()
  get.mockResolvedValue({})
  post.mockResolvedValue({})
})

describe('source workspace API', () => {
  it('keeps the cursor and fixed commit pair across list and detail reads', async () => {
    const { signal } = new AbortController()
    await listSourceCommits('project-1', 'history-cursor', signal)
    await listSourceDiffFiles('project-1', pair, null, signal)
    await getSourceDiffContent('project-1', pair, 'file/key', 'lines-cursor', signal)
    await getSourceAnalysisChain('project-1', 'chain-1', signal)
    expect(get.mock.calls).toEqual([
      [`${url}/commits`, { params: { cursor: 'history-cursor', limit: 20 }, signal }],
      [`${url}/diff`, { params: { ...pair, cursor: null, limit: 100 }, signal, timeout: 45_000 }],
      [
        `${url}/diff/file%2Fkey`,
        { params: { ...pair, cursor: 'lines-cursor', limit: 200 }, signal, timeout: 45_000 }
      ],
      [`${url}/analysis-chains/chain-1`, { signal }]
    ])
  })

  it('carries the expected revision or workspace snapshot and idempotency key on writes', async () => {
    const snapshot = {
      expectedHeadCommit: pair.targetCommit,
      expectedBaselineCommit: pair.baseCommit,
      expectedWorkspaceVersion: 4,
      afterConfirm: 'NONE' as const
    }
    await initializeSourceWorkspace('project-1', 'revision-1', 'init-key')
    await confirmSourceBaseline('project-1', snapshot, 'confirm-key')
    expect(post.mock.calls).toEqual([
      [
        `${url}/initialize`,
        { expectedSourceRevisionId: 'revision-1' },
        { headers: { 'Idempotency-Key': 'init-key' } }
      ],
      [`${url}/baseline-confirmations`, snapshot, { headers: { 'Idempotency-Key': 'confirm-key' } }]
    ])
  })
})
