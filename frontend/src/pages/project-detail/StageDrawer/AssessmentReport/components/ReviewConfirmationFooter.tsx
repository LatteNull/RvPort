import { type ReactNode, useCallback, useEffect, useMemo, useRef } from 'react'
import { Button, Modal } from 'antd'

import type { CurrentFixList, ReviewCounts } from '@/types/project/assessment-review'

import { currentConfirmedFixList } from '../../../assessmentConfirmation'
import ReviewSubmissionFeedback from './ReviewSubmissionFeedback'

import styles from './AssessmentWorkspace.module.scss'

export default function ReviewConfirmationFooter({
  reportId,
  version,
  counts,
  writable,
  pending,
  retryable,
  active,
  currentFixList,
  fresh,
  onFooterChange,
  onConfirmedChange,
  onManualRepair,
  onNextPending,
  nextPendingBusy = false,
  nextPendingError = false,
  confirm
}: {
  reportId: string
  version?: number
  counts?: ReviewCounts
  writable: boolean
  pending: boolean
  retryable: boolean
  active: boolean
  currentFixList?: CurrentFixList
  fresh: boolean
  onFooterChange?: (footer: ReactNode) => void
  onConfirmedChange?: (confirmed: boolean) => void
  onManualRepair?: () => void
  onNextPending?: () => void
  nextPendingBusy?: boolean
  nextPendingError?: boolean
  confirm: (version: number) => Promise<boolean>
}) {
  const [modal, modalContextHolder] = Modal.useModal()
  const confirmation = useRef<{ dialog: ReturnType<typeof modal.confirm> } | null>(null)
  const latest = useRef({ confirm, canConfirm: false, onNextPending })
  const hasNextPending = Boolean(onNextPending)
  const goNextPending = useCallback(() => latest.current.onNextPending?.(), [])
  const confirmed = Boolean(
    active &&
    fresh &&
    !pending &&
    !retryable &&
    currentConfirmedFixList(currentFixList, reportId, version)
  )
  const canRepair = confirmed && (currentFixList?.itemCount ?? 0) > 0
  const canConfirm = Boolean(
    active &&
    fresh &&
    writable &&
    !pending &&
    !retryable &&
    version !== undefined &&
    counts?.pendingReviewCount === 0 &&
    !confirmed
  )
  useEffect(() => {
    latest.current = { confirm, canConfirm, onNextPending }
  }, [confirm, canConfirm, onNextPending])
  const dismissConfirmation = useCallback(() => {
    confirmation.current?.dialog.destroy()
    confirmation.current = null
  }, [])
  useEffect(() => dismissConfirmation, [dismissConfirmation])
  useEffect(() => {
    if (!active) {
      dismissConfirmation()
      return
    }
    confirmation.current?.dialog.update({
      okButtonProps: { disabled: !canConfirm, loading: pending },
      cancelButtonProps: { disabled: pending },
      keyboard: !pending
    })
  }, [active, canConfirm, pending, dismissConfirmation])
  const openConfirmation = useCallback(() => {
    if (!canConfirm || !counts || version === undefined || confirmation.current) return
    const dialog: ReturnType<typeof modal.confirm> = modal.confirm({
      title: counts.toFixCount ? '确认提交待修复清单？' : '确认无需修复？',
      content: (
        <>
          <p>
            {counts.toFixCount
              ? `将提交 ${counts.toFixCount} 项待修复问题，用于后续迁移修复。`
              : '当前没有待修复问题，将记录本次无需修复的结果。'}
          </p>
          <p>后续修改问题处理结果，需要重新确认；已确认的历史记录不受影响。</p>
          <ReviewSubmissionFeedback onSaved={dismissConfirmation} />
        </>
      ),
      okText: '确认',
      cancelText: '取消',
      onCancel: () => {
        if (confirmation.current?.dialog === dialog) confirmation.current = null
      },
      // 使用显式关闭回调，避免用 rejected Promise 保持弹窗时产生未处理拒绝。
      onOk: (close: () => void) => {
        if (!latest.current.canConfirm) return
        void latest.current
          .confirm(version)
          .then((saved) => {
            if (!saved) return
            if (confirmation.current?.dialog === dialog) confirmation.current = null
            close()
          })
          .catch(() => undefined)
      }
    })
    confirmation.current = { dialog }
  }, [canConfirm, counts, modal, version, dismissConfirmation])
  useEffect(() => {
    onConfirmedChange?.(canRepair)
  }, [canRepair, onConfirmedChange])
  useEffect(() => () => onConfirmedChange?.(false), [onConfirmedChange])
  const footer = useMemo(
    () => (
      <div className={styles.footer} aria-label="报告清单操作">
        <span>
          {nextPendingError
            ? '待复核项读取失败，请重试。'
            : counts
              ? counts.pendingReviewCount
                ? `还有 ${counts.pendingReviewCount} 项待复核，可优先处理。`
                : confirmed
                  ? currentFixList?.itemCount === 0
                    ? '已确认无需修复。'
                    : '当前版本清单已确认。'
                  : '当前草稿尚未确认，请确认后用于后续流程。'
              : '正在读取全局复核状态…'}
        </span>
        <div>
          {canRepair && onManualRepair ? (
            <Button
              key="repair"
              type="primary"
              onClick={() => {
                dismissConfirmation()
                onManualRepair()
              }}
            >
              进入迁移修复
            </Button>
          ) : counts?.pendingReviewCount && hasNextPending ? (
            <Button
              type="primary"
              loading={nextPendingBusy}
              disabled={!writable || pending || retryable}
              onClick={goNextPending}
            >
              下一个待复核
            </Button>
          ) : (
            <Button
              key="confirm"
              type="primary"
              loading={pending}
              disabled={!canConfirm}
              onClick={openConfirmation}
            >
              {confirmed
                ? currentFixList?.itemCount === 0
                  ? '已确认无需修复'
                  : '清单已确认'
                : counts?.pendingReviewCount
                  ? `还需复核 ${counts.pendingReviewCount} 项`
                  : counts?.toFixCount
                    ? `提交待修复清单（${counts.toFixCount}）`
                    : '确认无需修复'}
            </Button>
          )}
        </div>
      </div>
    ),
    [
      counts,
      confirmed,
      currentFixList?.itemCount,
      canRepair,
      onManualRepair,
      hasNextPending,
      goNextPending,
      nextPendingBusy,
      nextPendingError,
      pending,
      retryable,
      writable,
      canConfirm,
      dismissConfirmation,
      openConfirmation
    ]
  )
  useEffect(() => {
    onFooterChange?.(active ? footer : undefined)
  }, [active, footer, onFooterChange])
  useEffect(() => () => onFooterChange?.(undefined), [onFooterChange])
  return (
    <>
      {!onFooterChange && active ? footer : null}
      {modalContextHolder}
    </>
  )
}
