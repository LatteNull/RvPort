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

/** 构建验证运行（后端 AiMigrationVerifyResponse）：summary 键由后端 Verdict/Runtime 写入。 */
export type AiMigrationVerificationStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'
  | 'TIMEOUT'

export interface AiMigrationVerificationArtifact {
  id: string
  artifactType: string
  contentType?: string | null
  sizeBytes: number
  summary: { artifactVersion?: number } | null
  createdAt: string
}

export interface AiMigrationVerification {
  id: string
  projectId: string
  taskId: string | null
  migrationRunId: string
  status: AiMigrationVerificationStatus
  summary: {
    verifyStatus?: 'PASS' | 'PARTIAL' | 'FAIL'
    verifyPartial?: boolean
    finalLine?: string | null
    failureReason?: string | null
    targetCount?: number
    passedCases?: number
    failedCases?: number
    skippedCases?: number
    roundsExceeded?: boolean
    reportSkipped?: boolean
  } | null
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
  artifacts: AiMigrationVerificationArtifact[]
}

/** 验证修复 diff 预览（后端 FixDiffView）：hasFixes=false 时后四项为 null。 */
export interface AiMigrationFixDiff {
  hasFixes: boolean
  baseRef?: string | null
  headRef?: string | null
  reason?: string | null
  files?: string[] | null
  patch?: string | null
}

/** 验证修复发布结果：published=true 时携带回灌产生的项目提交。 */
export interface AiMigrationFixPublishResult {
  published: boolean
  projectCommit?: string
  sourceRevisionId?: string
  message?: string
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
