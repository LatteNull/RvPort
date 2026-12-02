import { useContext } from 'react'
import { Alert, Button } from 'antd'

import { ReviewSubmissionContext } from '../reviewSubmissionContext'

export default function ReviewSubmissionFeedback({
  failed = false,
  onSaved
}: {
  failed?: boolean
  onSaved: () => void
}) {
  const state = useContext(ReviewSubmissionContext)
  if (!failed && (!state?.notice || state.notice.type === 'success')) return null
  return (
    <Alert
      showIcon
      type={state?.notice?.type ?? 'error'}
      title={state?.notice?.text ?? '操作未保存，请核对后重试。'}
      action={
        state?.retryable ? (
          <Button
            loading={state.pending}
            onClick={async () => {
              if (await state.retry()) onSaved()
            }}
          >
            重试原操作
          </Button>
        ) : undefined
      }
    />
  )
}
