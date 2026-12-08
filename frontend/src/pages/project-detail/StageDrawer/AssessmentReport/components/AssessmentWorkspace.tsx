import type { ReactNode, Ref } from 'react'

import AssessmentGenerationPanel from './AssessmentGenerationPanel'

interface WorkspaceProps {
  projectId: string
  onConfirmedChange: (confirmed: boolean) => void
  onReportVisibleChange?: (available: boolean) => void
  onFooterChange?: (footer: ReactNode) => void
  onManualRepair?: () => void
  onOpenSource?: () => void
  onOpenKnowledgeBase?: () => void
  refreshRef?: Ref<() => void>
  live: boolean
  regenerateOnOpen?: boolean
}

export default function AssessmentWorkspace({ live, ...props }: WorkspaceProps) {
  return <AssessmentGenerationPanel key={props.projectId} {...props} active={live} />
}
