import type { ProjectTaskStatus } from './task'

export type AiMigrationArtifactKind = 'diff' | 'result'
export type AiMigrationDownloadKind = AiMigrationArtifactKind | 'source' | 'patch-series'

export interface AiMigrationHistoryEntry {
  hash: string
  shortHash: string
  message: string
  type: string | null
  stage: string | null
  src: string | null
  reason: string | null
  label: string
  structured: boolean
  time: string
  current: boolean
}

export interface AiMigrationRollbackRequest {
  target: 'working-tree' | 'commit' | 'hard'
  commitHash?: string
  expectedProjectHeadCommit: string
  expectedWorkspaceVersion: number
}

export interface AiMigrationRollbackResponse {
  state: 'COMPLETED' | 'FAILED' | 'RECOVERY_REQUIRED'
  reasonCode: string | null
  head: string | null
  artifactTypes: string[]
}

export interface AiMigrationEditorWorkspace {
  aiCommit: string
  head: string
  files: string[]
}

export interface AiMigrationEdit {
  path: string
  content: string
}

export interface AiMigrationSavedCommit {
  baseCommit: string
  commit: string
}

export interface AiMigrationRun {
  id: string
  projectId: string
  taskId: string | null
  scanRunId: string | null
  sourceRevisionId: string | null
  reportId?: string | null
  status: ProjectTaskStatus
  summary: {
    missingCount?: number
    artifactVersion?: number
    migrationProjectionState?: string
    sourcePublication?: { status?: string }
  } | null
  itemCount: number
  doneCount: number
  falsePositiveCount: number
  pendingCount: number
  createdAt: string
  artifacts: Array<{ id: string; artifactType: string }>
}

export interface AiMigrationArtifactContent {
  kind: AiMigrationArtifactKind
  filename: string
  content: string
  truncated: boolean
}

export type AiMigrationResultStatus = 'DONE' | 'NO_WORK_NEEDED' | 'PENDING'

export interface AiMigrationResultEntry {
  id: string
  status: AiMigrationResultStatus
  changeSummary?: string
  files: string[]
  reason?: string
}

export interface AiMigrationResult {
  expectedCount: number
  missingCount: number
  unknownIds: string[]
  duplicateIds: string[]
  entries: AiMigrationResultEntry[]
}
