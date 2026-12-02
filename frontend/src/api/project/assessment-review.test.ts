import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { AxiosError, AxiosHeaders } from 'axios'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import { resetAuthStoreForTests } from '@/store/authStore'
import type {
  AssessmentGenerateRequest,
  ManualReviewItemRequest
} from '@/types/project/assessment-review'

import { requestClient, resetRequestClientForTests } from '../request'
import {
  addAssessmentManualItem,
  confirmAssessmentFixList,
  generateAssessment,
  getAssessmentConfirmation,
  getAssessmentConfirmationDownloadUrl,
  getAssessmentConfirmations,
  getAssessmentInputPreview,
  getAssessmentLatest,
  getAssessmentReadiness,
  getAssessmentReviewItem,
  getAssessmentReviewItems,
  getAssessmentSourceContext,
  getAssessmentSourceFiles,
  patchAssessmentReviewItems
} from './assessment-review'

const defaultAdapter = requestClient.defaults.adapter
const calls: InternalAxiosRequestConfig[] = []
let result: unknown
let failure: { status: number; code: string; details?: unknown } | undefined

function response(config: InternalAxiosRequestConfig, data: unknown, status = 200): AxiosResponse {
  return { config, data, status, statusText: String(status), headers: new AxiosHeaders() }
}

beforeEach(() => {
  calls.length = 0
  result = null
  failure = undefined
  resetRequestClientForTests()
  resetAuthStoreForTests()
  window.history.replaceState({}, '', '/login')
  requestClient.defaults.adapter = async (config) => {
    calls.push(config)
    if (config.url === '/auth/csrf')
      return response(config, {
        data: { token: 'token', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf' }
      })
    if (failure)
      throw new AxiosError(
        'Backend rejected request',
        undefined,
        config,
        undefined,
        response(
          config,
          { error: { code: failure.code, message: '请求失败', details: failure.details } },
          failure.status
        )
      )
    return response(config, { data: result, traceId: 'trace', timestamp: '2026-11-20T00:00:00Z' })
  }
})

afterEach(() => {
  requestClient.defaults.adapter = defaultAdapter
  resetRequestClientForTests()
  resetAuthStoreForTests()
})

const generation: AssessmentGenerateRequest = {
  sourceRevisionId: 'source',
  mode: 'STANDARD',
  selectionToken: 'selected',
  baseReportId: null,
  expectedDraftVersion: null
}
const manual: ManualReviewItemRequest = {
  expectedVersion: 3,
  fileKey: 'source-key',
  sourceContentHash: 'source-hash',
  range: { startLine: 1, startColumn: 1, endLine: 2, endColumn: 3 },
  description: '原始描述',
  repairReason: '需要迁移'
}

describe('assessment review HTTP contract', () => {
  it.each([
    [
      () => getAssessmentReadiness('p', 's'),
      '/projects/p/reports/evaluation/readiness',
      { sourceRevisionId: 's' }
    ],
    [
      () => getAssessmentLatest('p', 's'),
      '/projects/p/reports/evaluation/latest',
      { sourceRevisionId: 's' }
    ],
    [
      () =>
        getAssessmentInputPreview('p', { page: 2, pageSize: 200, sourceType: 'DEPENDENCY_RESULT' }),
      '/projects/p/reports/evaluation/input-preview',
      { page: 2, pageSize: 200, sourceType: 'DEPENDENCY_RESULT' }
    ],
    [
      () =>
        getAssessmentReviewItems('r', {
          page: 2,
          draftVersion: 4,
          keyword: '中 文',
          reviewState: 'EXCLUDED',
          sortBy: 'path',
          sortOrder: 'desc'
        }),
      '/reports/r/review-items',
      {
        page: 2,
        draftVersion: 4,
        keyword: '中 文',
        reviewState: 'EXCLUDED',
        sortBy: 'path',
        sortOrder: 'desc'
      }
    ],
    [
      () =>
        getAssessmentReviewItem('r', 'i', {
          include: 'history',
          historyPage: 2,
          historyPageSize: 50
        }),
      '/reports/r/review-items/i',
      { include: 'history', historyPage: 2, historyPageSize: 50 }
    ],
    [
      () => getAssessmentSourceFiles('r', { parentKey: 'dir', page: 2 }),
      '/reports/r/source-files',
      { parentKey: 'dir', page: 2 }
    ],
    [
      () => getAssessmentSourceContext('r', 'key/#中文', { startLine: 1, endLine: 500 }),
      '/reports/r/source-files/key%2F%23%E4%B8%AD%E6%96%87/context',
      { startLine: 1, endLine: 500 }
    ],
    [
      () => getAssessmentConfirmations('r', { page: 2 }),
      '/reports/r/fix-list-confirmations',
      { page: 2 }
    ],
    [
      () => getAssessmentConfirmation('r', 'c', { page: 2, scope: 'TO_FIX' }),
      '/reports/r/fix-list-confirmations/c',
      { page: 2, scope: 'TO_FIX' }
    ]
  ] as const)('preserves route and query parameters for %s', async (invoke, url, params) => {
    result = { items: [], total: 0, page: 1, pageSize: 50, hasMore: false }
    await expect(invoke()).resolves.toEqual(result)
    expect(calls).toHaveLength(1)
    expect(calls[0]).toMatchObject({ method: 'get', url, params })
  })

  it.each([
    [
      () => generateAssessment('p', generation, 'generate-key'),
      'post',
      '/projects/p/reports/evaluation',
      generation,
      'generate-key'
    ],
    [
      () =>
        patchAssessmentReviewItems(
          'r',
          { expectedVersion: 4, items: [{ id: 'i', action: 'EXCLUDE', reason: '无需迁移' }] },
          'patch-key'
        ),
      'patch',
      '/reports/r/review-items',
      { expectedVersion: 4, items: [{ id: 'i', action: 'EXCLUDE', reason: '无需迁移' }] },
      'patch-key'
    ],
    [
      () => addAssessmentManualItem('r', manual, 'manual-key'),
      'post',
      '/reports/r/review-items',
      manual,
      'manual-key'
    ],
    [
      () => confirmAssessmentFixList('r', 4, 'confirm-key'),
      'post',
      '/reports/r/fix-list-confirmations',
      { expectedVersion: 4 },
      'confirm-key'
    ]
  ] as const)(
    'sends explicit idempotency and CSRF headers for %s',
    async (invoke, method, url, body, key) => {
      result = { saved: true }
      await expect(invoke()).resolves.toEqual(result)
      expect(calls).toHaveLength(2)
      expect(calls[1]).toMatchObject({ method, url })
      expect(JSON.parse(calls[1].data as string)).toEqual(body)
      expect(calls[1].headers.get('Idempotency-Key')).toBe(key)
      expect(calls[1].headers.get('X-CSRF-TOKEN')).toBe('token')
    }
  )

  it('keeps the previous report when the latest attempt failed and accepts null source readiness', async () => {
    result = {
      currentReport: { reportId: 'usable', status: 'SUCCEEDED' },
      latestGeneration: { reportId: 'failed', status: 'FAILED' }
    }
    const latest = await getAssessmentLatest('p')
    expect(latest.currentReport?.reportId).toBe('usable')
    expect(latest.latestGeneration?.status).toBe('FAILED')
    result = { sourceRevisionId: null, sources: [], canGenerateStandard: false, aiBlockers: [] }
    await expect(getAssessmentReadiness('p')).resolves.toEqual(result)
  })

  it('keeps global counts separate from filtered counts and a single page', async () => {
    result = {
      items: [],
      total: 0,
      page: 4,
      pageSize: 1,
      hasMore: false,
      draftVersion: 9,
      draftSummary: { version: 9, total: 50, pendingReviewCount: 20, toFixCount: 30 },
      filteredSummary: { total: 0, pendingReviewCount: 0, toFixCount: 0 }
    }
    const page = await getAssessmentReviewItems('r', { page: 4, pageSize: 1 })
    expect(page.draftSummary.pendingReviewCount).toBe(20)
    expect(page.filteredSummary.total).toBe(0)
    expect(page.items).toEqual([])
  })

  it('preserves unavailable source reasons and confirmation snapshot envelopes', async () => {
    result = { contextAvailable: false, reasonCode: 'SOURCE_CONTENT_CHANGED', lines: [] }
    await expect(getAssessmentSourceContext('r', 'f')).resolves.toEqual(result)
    result = {
      confirmationId: 'c',
      items: [{ itemId: 'i', reviewState: 'EXCLUDED', snapshot: { relative_path: 'x.c' } }]
    }
    const confirmation = await getAssessmentConfirmation('r', 'c')
    expect(confirmation.items[0].snapshot.relative_path).toBe('x.c')
  })

  it.each([
    [401, 'AUTH_REQUIRED'],
    [403, 'ACCESS_DENIED'],
    [404, 'REPORT_NOT_FOUND'],
    [400, 'REPORT_REQUEST_INVALID'],
    [409, 'REPORT_DRAFT_CONFLICT'],
    [409, 'REPORT_CONTEXT_CHANGED'],
    [409, 'REPORT_PENDING_REVIEW']
  ])(
    'preserves status %s and error code %s without converting failure to data',
    async (status, code) => {
      failure = { status, code, details: { currentVersion: 8 } }
      await expect(getAssessmentReviewItems('r')).rejects.toMatchObject({
        response: { status, data: { error: { code, details: { currentVersion: 8 } } } }
      })
      expect(calls).toHaveLength(1)
    }
  )

  it('preserves the actual flat backend error envelope and version details', async () => {
    requestClient.defaults.adapter = async (config) => {
      throw new AxiosError(
        'Conflict',
        undefined,
        config,
        undefined,
        response(
          config,
          {
            code: 'REPORT_DRAFT_CONFLICT',
            message: '复核草稿已经变化',
            details: { currentVersion: 8 },
            traceId: 'trace'
          },
          409
        )
      )
    }
    await expect(getAssessmentReviewItems('r')).rejects.toMatchObject({
      response: {
        status: 409,
        data: { code: 'REPORT_DRAFT_CONFLICT', details: { currentVersion: 8 } }
      }
    })
  })

  it('lets the caller reuse the same key on retry without silently retrying a conflict', async () => {
    failure = { status: 409, code: 'REPORT_SELECTION_CHANGED' }
    await expect(generateAssessment('p', generation, 'stable-key')).rejects.toBeInstanceOf(
      AxiosError
    )
    expect(calls.filter((call) => call.url !== '/auth/csrf')).toHaveLength(1)
    failure = undefined
    result = { id: 'task', reportId: 'report' }
    await expect(generateAssessment('p', generation, 'stable-key')).resolves.toEqual(result)
    const writes = calls.filter((call) => call.url !== '/auth/csrf')
    expect(writes.map((call) => call.headers.get('Idempotency-Key'))).toEqual([
      'stable-key',
      'stable-key'
    ])
    expect(writes[0].data).toBe(writes[1].data)
  })
})

it('scopes fixed downloads to an encoded confirmation id', () => {
  expect(getAssessmentConfirmationDownloadUrl('report-1', 'confirmation/1', 'JSON')).toBe(
    '/api/reports/report-1/download?format=JSON&confirmationId=confirmation%2F1'
  )
})
