import { generateUuid } from '@/utils/uuid'
import { useRef, useState } from 'react'
import { isAxiosError } from 'axios'

import {
  addAssessmentManualItem,
  confirmAssessmentFixList,
  patchAssessmentReviewItems
} from '@/api/project/assessment-review'
import type {
  FixListConfirmationResult,
  ManualReviewItemRequest,
  ManualReviewItemResponse,
  ReviewPatchItem,
  ReviewPatchRequest,
  ReviewPatchResponse
} from '@/types/project/assessment-review'

export type ReviewAction = ReviewPatchItem['action']
type Attempt =
  | { body: ReviewPatchRequest; key: string; kind: 'review' }
  | { body: ManualReviewItemRequest; key: string; kind: 'manual' }
  | { body: { expectedVersion: number }; key: string; kind: 'confirm' }

/** 不确定的写入结果只能重放原请求，不能换键重复执行。 */
export function useAssessmentReviewActions({
  reportId,
  version,
  writable,
  synchronize,
  canConfirm = false
}: {
  reportId: string
  version?: number
  writable: boolean
  canConfirm?: boolean
  synchronize: (
    result?: ReviewPatchResponse | ManualReviewItemResponse | FixListConfirmationResult
  ) => Promise<unknown>
}) {
  const inFlight = useRef(false)
  const attempt = useRef<Attempt | null>(null)
  const [pending, setPending] = useState(false)
  const [retryable, setRetryable] = useState(false)
  const [sourceSelectionVersion, setSourceSelectionVersion] = useState(0)
  const [manualSaveVersions, setManualSaveVersions] = useState<Record<string, string>>({})
  const [notice, setNotice] = useState<{ type: 'error' | 'success' | 'warning'; text: string }>()
  const execute = async (request: Attempt) => {
    if (inFlight.current) return false
    inFlight.current = true
    setPending(true)
    setNotice(undefined)
    try {
      const result =
        request.kind === 'confirm'
          ? await confirmAssessmentFixList(reportId, request.body.expectedVersion, request.key)
          : request.kind === 'manual'
            ? await addAssessmentManualItem(reportId, request.body, request.key)
            : await patchAssessmentReviewItems(reportId, request.body, request.key)
      attempt.current = null
      setRetryable(false)
      if ('item' in result && result.item.fileKey) {
        const savedFileKey = result.item.fileKey
        setManualSaveVersions((old) => ({ ...old, [savedFileKey]: result.item.id }))
      }
      // 写入成功后即使读取失败，也不能把写入当成失败再次提交。
      const refreshed = await synchronize(result).then(
        () => true,
        () => false
      )
      setNotice(
        refreshed
          ? {
              type: 'success',
              text:
                request.kind === 'confirm'
                  ? '清单已确认。'
                  : request.kind === 'manual'
                    ? '人工补充项已保存。'
                    : '复核已保存。'
            }
          : { type: 'warning', text: '复核已保存，但最新状态读取失败，请刷新列表。' }
      )
      return true
    } catch (error) {
      const status = isAxiosError(error) ? error.response?.status : undefined
      const code = isAxiosError(error)
        ? (error.response?.data?.error?.code ?? error.response?.data?.code)
        : undefined
      if (status === 409) {
        if (code === 'SOURCE_CONTENT_CHANGED' || code === 'SOURCE_CONTEXT_UNAVAILABLE')
          setSourceSelectionVersion((old) => old + 1)
        attempt.current = null
        setRetryable(false)
        const refreshed = await synchronize().then(
          () => true,
          () => false
        )
        setNotice({
          type: 'warning',
          text:
            code === 'SOURCE_CONTENT_CHANGED' || code === 'SOURCE_CONTEXT_UNAVAILABLE'
              ? '固定源码已失效或不可读，已重新读取。请重新选择有效源码范围。'
              : refreshed
                ? '复核草稿或报告资格已变化，已重新读取服务端状态。请核对后重新操作。'
                : '复核草稿或报告资格已变化，最新状态读取失败，请刷新后再操作。'
        })
      } else if (!status || status >= 500 || status === 408) {
        setRetryable(true)
        setNotice({ type: 'error', text: '提交结果暂未确认，请重试原操作以核实结果。' })
      } else {
        attempt.current = null
        setRetryable(false)
        setNotice({
          type: 'error',
          text:
            status === 403
              ? '没有复核权限，请刷新或联系项目负责人。'
              : request.kind === 'manual'
                ? '人工补充未保存，请检查选区、问题描述和修复原因后重试。'
                : '复核未保存，请检查操作及排除原因后重试。'
        })
      }
      return false
    } finally {
      inFlight.current = false
      setPending(false)
    }
  }
  const submit = (ids: string[], action: ReviewAction, reason?: string) => {
    if (!writable || version === undefined || inFlight.current || attempt.current)
      return Promise.resolve(false)
    const unique = [...new Set(ids)]
    if (
      !unique.length ||
      unique.length > 500 ||
      (action === 'EXCLUDE' && (!reason?.trim() || reason.trim().length > 4000))
    ) {
      setNotice({ type: 'error', text: '请选择 1–500 项；排除需填写不超过 4000 字的原因。' })
      return Promise.resolve(false)
    }
    const request: Attempt = {
      kind: 'review',
      key: generateUuid(),
      body: {
        expectedVersion: version,
        items: unique.map((id): ReviewPatchItem =>
          action === 'EXCLUDE' ? { id, action, reason: reason!.trim() } : { id, action }
        )
      }
    }
    attempt.current = request
    return execute(request)
  }
  const submitManual = (body: ManualReviewItemRequest) => {
    if (!writable || version === undefined || inFlight.current || attempt.current)
      return Promise.resolve(false)
    const { range } = body
    if (
      !body.fileKey ||
      !body.sourceContentHash?.trim() ||
      !body.description?.trim() ||
      !body.repairReason?.trim() ||
      body.description.length > 4000 ||
      body.repairReason.length > 4000 ||
      !Number.isSafeInteger(body.expectedVersion) ||
      !range ||
      ![range.startLine, range.startColumn, range.endLine, range.endColumn].every(
        (value) => Number.isSafeInteger(value) && value > 0
      ) ||
      body.expectedVersion < 0 ||
      range.endLine - range.startLine + 1 > 1000 ||
      range.endLine < range.startLine ||
      (range.startLine === range.endLine && range.endColumn <= range.startColumn)
    ) {
      setNotice({
        type: 'error',
        text: '请选择有效固定源码，并填写问题描述和修复原因（各最多 4000 字）。'
      })
      return Promise.resolve(false)
    }
    const request: Attempt = { kind: 'manual', key: generateUuid(), body }
    attempt.current = request
    return execute(request)
  }
  const confirm = (expectedVersion: number) => {
    if (
      !writable ||
      !canConfirm ||
      inFlight.current ||
      attempt.current ||
      !Number.isSafeInteger(expectedVersion) ||
      expectedVersion < 0
    )
      return Promise.resolve(false)
    const request: Attempt = {
      kind: 'confirm',
      key: generateUuid(),
      body: { expectedVersion }
    }
    attempt.current = request
    return execute(request)
  }
  return {
    pending,
    retryable,
    notice,
    submit,
    submitManual,
    confirm,
    manualSaveVersions,
    sourceSelectionVersion,
    retry: () => (attempt.current ? execute(attempt.current) : Promise.resolve(false))
  }
}
