import { useState } from 'react'
import { Input } from 'antd'

import BaseModal from '@/components/BaseModal'
import type { ManualReviewItemRequest } from '@/types/project/assessment-review'

import type { ManualSelectionSnapshot } from '../manualSourceSelection'
import ReviewSubmissionFeedback from './ReviewSubmissionFeedback'

import styles from './AssessmentWorkspace.module.scss'

export default function ManualReviewItemForm({
  selection,
  disabled,
  pending,
  submit,
  draft,
  onDraftChange,
  complete,
  cancel
}: {
  selection: ManualSelectionSnapshot
  disabled: boolean
  pending: boolean
  submit: (body: ManualReviewItemRequest) => Promise<boolean>
  draft: { description: string; repairReason: string }
  onDraftChange: (value: { description: string; repairReason: string }) => void
  complete: (saved: boolean) => void
  cancel: () => void
}) {
  const { description, repairReason } = draft
  const [invalid, setInvalid] = useState(false)
  const [failed, setFailed] = useState(false)
  const { startLine, endLine, endColumn } = selection.body.range
  const lastSelectedLine = endColumn === 1 && endLine > startLine ? endLine - 1 : endLine
  return (
    <BaseModal
      visible
      title="新增修复项"
      busy={pending}
      maskClosable={false}
      okText="加入待修复清单"
      cancelText="取消"
      okButtonProps={{ disabled }}
      onCancel={cancel}
      onOk={async () => {
        if (
          !description.trim() ||
          !repairReason.trim() ||
          description.trim().length > 4000 ||
          repairReason.trim().length > 4000
        ) {
          setInvalid(true)
          return
        }
        const saved = await submit({
          ...selection.body,
          description: description.trim(),
          repairReason: repairReason.trim()
        })
        if (saved) complete(true)
        else setFailed(true)
      }}
    >
      <ReviewSubmissionFeedback failed={failed} onSaved={() => complete(true)} />
      <div className={styles.manualIssueForm} role="group" aria-label="从选中代码补充待修复项">
        <div className={styles.manualIssueHeading}>
          <strong>选中代码</strong>
          <span>
            {selection.path}:{startLine}
            {lastSelectedLine !== startLine ? `–${lastSelectedLine}` : ''}
          </span>
        </div>
        <div className={styles.manualIssueCode} title={selection.code}>
          {selection.code}
        </div>
        <label className={styles.manualIssueField}>
          问题描述
          <Input
            disabled={disabled || pending}
            aria-label="问题描述"
            aria-required
            aria-invalid={invalid && !description.trim()}
            aria-describedby={invalid ? 'manual-repair-required' : undefined}
            value={description}
            maxLength={4000}
            status={invalid && !description.trim() ? 'error' : undefined}
            onChange={(event) => {
              onDraftChange({ ...draft, description: event.target.value })
              setInvalid(false)
            }}
          />
        </label>
        <label className={styles.manualIssueField}>
          修复原因
          <Input.TextArea
            disabled={disabled || pending}
            aria-label="修复原因"
            aria-required
            aria-invalid={invalid && !repairReason.trim()}
            aria-describedby={invalid ? 'manual-repair-required' : undefined}
            rows={3}
            maxLength={4000}
            value={repairReason}
            status={invalid && !repairReason.trim() ? 'error' : undefined}
            onChange={(event) => {
              onDraftChange({ ...draft, repairReason: event.target.value })
              setInvalid(false)
            }}
          />
        </label>
        {invalid ? (
          <span id="manual-repair-required" role="alert">
            请填写问题描述和修复原因（各最多 4000 字）。
          </span>
        ) : null}
      </div>
    </BaseModal>
  )
}
