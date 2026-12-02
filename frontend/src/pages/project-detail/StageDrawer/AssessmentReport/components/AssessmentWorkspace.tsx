import type { ReactNode } from 'react'

import AssessmentGenerationPanel from './AssessmentGenerationPanel'

interface WorkspaceProps {
  projectId: string
  onConfirmedChange: (confirmed: boolean) => void
  onFooterChange?: (footer: ReactNode) => void
  onManualRepair?: () => void
  live: boolean
  regenerateOnOpen?: boolean
}

export default function AssessmentWorkspace({ live, ...props }: WorkspaceProps) {
  return <AssessmentGenerationPanel key={props.projectId} {...props} active={live} />
}
