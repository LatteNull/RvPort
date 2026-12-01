import { createContext } from 'react'

import type { useAssessmentReviewActions } from './useAssessmentReviewActions'

export const ReviewSubmissionContext = createContext<Pick<
  ReturnType<typeof useAssessmentReviewActions>,
  'notice' | 'retry' | 'retryable' | 'pending'
> | null>(null)
