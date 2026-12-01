import { act, renderHook } from '@testing-library/react'
import { AxiosError } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { createReviewPage } from '@/test/assessment-review-browser-fixtures'

import { useAssessmentReviewActions } from './useAssessmentReviewActions'

const patch = vi.hoisted(() => vi.fn())
const add = vi.hoisted(() => vi.fn())
const confirm = vi.hoisted(() => vi.fn())
vi.mock('@/api/project/assessment-review', () => ({
  confirmAssessmentFixList: confirm,
  addAssessmentManualItem: add,
  patchAssessmentReviewItems: patch
}))
const failed = (status: number) =>
  new AxiosError('failed', undefined, undefined, undefined, { status } as never)
const result = { ...createReviewPage(), changedItems: [] }
beforeEach(() => {
  confirm.mockReset()
  add.mockReset()
  patch.mockReset()
  patch.mockResolvedValue(result)
})
function setup(writable = true, version: number | undefined = 3) {
  const synchronize = vi.fn().mockResolvedValue(undefined)
  return {
    synchronize,
    ...renderHook(() =>
      useAssessmentReviewActions({ reportId: 'report-1', version, writable, synchronize })
    )
  }
}
describe('review writes', () => {
  it.each(['INCLUDE', 'RESTORE'] as const)(
    'submits %s once per id and synchronizes the server result',
    async (action) => {
      const { result: hook, synchronize } = setup()
      await act(async () => {
        expect(await hook.current.submit(['a', 'a', 'b'], action)).toBe(true)
      })
      expect(patch).toHaveBeenCalledWith(
        'report-1',
        {
          expectedVersion: 3,
          items: [
            { id: 'a', action },
            { id: 'b', action }
          ]
        },
        expect.any(String)
      )
      expect(synchronize).toHaveBeenCalledWith(result)
    }
  )
  it('requires a bounded reason and submits trimmed exclusion text', async () => {
    const { result: hook } = setup()
    await act(async () => {
      await hook.current.submit(['a'], 'EXCLUDE', '  ')
      await hook.current.submit(['a'], 'EXCLUDE', 'x'.repeat(4001))
      await hook.current.submit([], 'INCLUDE')
      await hook.current.submit(
        Array.from({ length: 501 }, (_, i) => String(i)),
        'INCLUDE'
      )
    })
    expect(patch).not.toHaveBeenCalled()
    await act(async () => {
      await hook.current.submit(['a'], 'EXCLUDE', ' 已验证无需修复 ')
    })
    expect(patch.mock.calls[0][1].items).toEqual([
      { id: 'a', action: 'EXCLUDE', reason: '已验证无需修复' }
    ])
  })
  it('accepts exactly 500 ids and a 4000-character reason', async () => {
    const { result: hook } = setup()
    await act(async () => {
      await hook.current.submit(
        Array.from({ length: 500 }, (_, i) => String(i)),
        'EXCLUDE',
        'x'.repeat(4000)
      )
    })
    expect(patch.mock.calls[0][1].items).toHaveLength(500)
  })
  it('does not submit a read-only draft or an unknown version', async () => {
    const { result: hook } = setup(false)
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
    })
    const unknown = renderHook(() =>
      useAssessmentReviewActions({ reportId: 'report-1', writable: true, synchronize: vi.fn() })
    )
    await act(async () => {
      await unknown.result.current.submit(['a'], 'INCLUDE')
    })
    expect(patch).not.toHaveBeenCalled()
  })
  it('locks rapid duplicate clicks until the request settles', async () => {
    let finish!: (value: typeof result) => void
    patch.mockReturnValue(
      new Promise((resolve) => {
        finish = resolve
      })
    )
    const { result: hook } = setup()
    let first!: Promise<boolean>
    await act(async () => {
      first = hook.current.submit(['a'], 'INCLUDE')
      await hook.current.submit(['a'], 'INCLUDE')
    })
    expect(patch).toHaveBeenCalledTimes(1)
    await act(async () => {
      finish(result)
      await first
    })
  })
  it.each([undefined, 503, 408])(
    'replays the same body and key after uncertain status %s',
    async (status) => {
      patch
        .mockRejectedValueOnce(status ? failed(status) : new Error('network'))
        .mockResolvedValue(result)
      const { result: hook } = setup()
      await act(async () => {
        await hook.current.submit(['a'], 'EXCLUDE', '原因')
      })
      expect(hook.current.retryable).toBe(true)
      const original = patch.mock.calls[0]
      await act(async () => {
        await hook.current.submit(['b'], 'INCLUDE')
        await hook.current.retry()
      })
      expect(patch).toHaveBeenCalledTimes(2)
      expect(patch.mock.calls[1]).toEqual(original)
      expect(hook.current.retryable).toBe(false)
    }
  )
  it('refreshes a conflict without replaying and requires a new explicit action', async () => {
    patch.mockRejectedValueOnce(failed(409)).mockResolvedValue(result)
    const { result: hook, synchronize } = setup()
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
    })
    expect(synchronize).toHaveBeenCalledWith()
    expect(hook.current.notice?.type).toBe('warning')
    await act(async () => {
      await hook.current.retry()
    })
    expect(patch).toHaveBeenCalledTimes(1)
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
    })
    expect(patch.mock.calls[1][2]).not.toBe(patch.mock.calls[0][2])
  })
  it.each([400, 403])('shows a definite rejection for status %s without retry', async (status) => {
    patch.mockRejectedValue(failed(status))
    const { result: hook } = setup()
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
    })
    expect(hook.current.retryable).toBe(false)
    expect(hook.current.notice?.type).toBe('error')
  })
  it('does not retry a committed write if synchronizing reads fails', async () => {
    const { result: hook, synchronize } = setup()
    synchronize.mockRejectedValue(new Error('read failed'))
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
      await hook.current.retry()
    })
    expect(patch).toHaveBeenCalledTimes(1)
    expect(hook.current.retryable).toBe(false)
  })
})

const manual = {
  expectedVersion: 3,
  fileKey: 'file',
  sourceContentHash: 'hash',
  range: { startLine: 1001, startColumn: 1, endLine: 1001, endColumn: 4 },
  description: '问题描述',
  repairReason: '修复原因'
}
describe('manual fixed-source writes', () => {
  it('submits fixed metadata with the captured version and selects server-created data on sync', async () => {
    const saved = { ...result, item: { id: 'new', origin: 'MANUAL' } }
    add.mockResolvedValue(saved)
    const { result: hook, synchronize } = setup()
    await act(async () => {
      expect(await hook.current.submitManual(manual)).toBe(true)
    })
    expect(add).toHaveBeenCalledWith('report-1', manual, expect.any(String))
    expect(synchronize).toHaveBeenCalledWith(saved)
    expect(hook.current.notice?.text).toBe('人工补充项已保存。')
    expect(patch).not.toHaveBeenCalled()
  })
  it.each([
    { description: ' ' },
    { repairReason: '' },
    { description: 'x'.repeat(4001) },
    { sourceContentHash: '' },
    { range: { startLine: 0, startColumn: 1, endLine: 1, endColumn: 2 } },
    { range: { startLine: 1, startColumn: 2, endLine: 1, endColumn: 2 } },
    { range: { startLine: 1, startColumn: 1, endLine: 1001, endColumn: 1 } }
  ])('blocks invalid manual input %j', async (change) => {
    const { result: hook } = setup()
    await act(async () => {
      expect(await hook.current.submitManual({ ...manual, ...change })).toBe(false)
    })
    expect(add).not.toHaveBeenCalled()
  })
  it('shares the write lock with review actions and replays a lost POST with the original key', async () => {
    add
      .mockRejectedValueOnce(new Error('lost response'))
      .mockResolvedValue({ ...result, item: { id: 'new' } })
    const { result: hook } = setup()
    await act(async () => {
      await hook.current.submitManual(manual)
    })
    const original = add.mock.calls[0]
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
      await hook.current.submitManual({ ...manual, description: 'another' })
      await hook.current.retry()
    })
    expect(patch).not.toHaveBeenCalled()
    expect(add.mock.calls).toHaveLength(2)
    expect(add.mock.calls[1]).toEqual(original)
  })
  it.each(['SOURCE_CONTENT_CHANGED', 'SOURCE_CONTEXT_UNAVAILABLE'])(
    'refreshes %s and requires a new selection',
    async (code) => {
      const error = new AxiosError('conflict', undefined, undefined, undefined, {
        status: 409,
        data: { code }
      } as never)
      add.mockRejectedValue(error)
      const { result: hook, synchronize } = setup()
      await act(async () => {
        await hook.current.submitManual(manual)
      })
      expect(synchronize).toHaveBeenCalledWith()
      expect(hook.current.notice?.text).toContain('请重新选择有效源码范围')
      expect(hook.current.retryable).toBe(false)
    }
  )
  it('does not allow manual submission on a read-only report', async () => {
    const { result: hook } = setup(false)
    await act(async () => {
      await hook.current.submitManual(manual)
    })
    expect(add).not.toHaveBeenCalled()
  })
})

describe('server confirmation writes', () => {
  const saved = {
    confirmationId: 'c',
    availableForCurrentWorkflow: true,
    itemCount: 0,
    confirmationState: 'CONFIRMED_EMPTY'
  }
  function render(canConfirm = true) {
    const synchronize = vi.fn().mockResolvedValue(undefined)
    return {
      synchronize,
      ...renderHook(() =>
        useAssessmentReviewActions({
          reportId: 'report-1',
          version: 3,
          writable: true,
          canConfirm,
          synchronize
        })
      )
    }
  }
  it('does not confirm when global pending items remain', async () => {
    const { result: hook } = render(false)
    await act(async () => {
      await hook.current.confirm(3)
    })
    expect(confirm).not.toHaveBeenCalled()
  })
  it('confirms the captured version and synchronizes server state', async () => {
    confirm.mockResolvedValue(saved)
    const { result: hook, synchronize } = render()
    await act(async () => {
      await hook.current.confirm(2)
    })
    expect(confirm).toHaveBeenCalledWith('report-1', 2, expect.any(String))
    expect(synchronize).toHaveBeenCalledWith(saved)
    expect(hook.current.notice?.text).toBe('清单已确认。')
  })
  it('retries a lost confirmation with the same key and captured version', async () => {
    confirm.mockRejectedValueOnce(new Error('lost')).mockResolvedValue(saved)
    const { result: hook } = render()
    await act(async () => {
      await hook.current.confirm(3)
    })
    const original = confirm.mock.calls[0]
    await act(async () => {
      await hook.current.submit(['a'], 'INCLUDE')
      await hook.current.retry()
    })
    expect(confirm.mock.calls[1]).toEqual(original)
    expect(patch).not.toHaveBeenCalled()
  })
  it('refreshes a pending-review/version conflict without automatic confirmation', async () => {
    confirm.mockRejectedValue(failed(409))
    const { result: hook, synchronize } = render()
    await act(async () => {
      await hook.current.confirm(3)
    })
    expect(synchronize).toHaveBeenCalledWith()
    expect(hook.current.notice?.type).toBe('warning')
    expect(confirm).toHaveBeenCalledTimes(1)
  })
})
