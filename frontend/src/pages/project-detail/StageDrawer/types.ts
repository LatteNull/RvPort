import type { ProjectStageDetailStatus, ProjectWorkflowStageStatus } from '@/types/project'

export interface StageDrawerStage {
  id: string
  order: number
  title: string
  subtitle: string
  status: ProjectStageDetailStatus
}

export interface StageDrawerProps {
  projectId?: string
  migrationRunId?: string
  assessmentReportId?: string
  regenerateAssessment?: boolean
  visible: boolean
  presentation?: 'drawer' | 'panel'
  stage?: StageDrawerStage | null
  onClose: () => void
  onStageChange?: (stageId: string) => void
  onDirtyChange?: (dirty: boolean) => void
  workflowStages?: ProjectWorkflowStageStatus[]
}
