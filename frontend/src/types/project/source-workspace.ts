export type SourceWorkspaceState =
  'UNINITIALIZED' | 'READY' | 'EDITING' | 'BASELINE_PENDING' | 'RECOVERY_REQUIRED'

export interface SourceWorkspace {
  state: SourceWorkspaceState
  workspaceVersion: number | null
  initialCommit: string | null
  baselineCommit: string | null
  headCommit: string | null
  baselineRevisionId: string | null
  headRevisionId: string | null
  hasPendingBaseline?: boolean
  pendingCommitCount: number
  canConfirmBaseline: boolean
  canStartAnalysis: boolean
  canGenerateReport: boolean
  reason: string | null
  analysisChain: SourceAnalysisChainSummary | null
}

export interface SourceCommit {
  commit: string
  parentCommit: string | null
  revisionId: string
  sequence: number
  origin: string
  summary: string
  createdAt: string
  isInitial: boolean
  isBaseline: boolean
  isHead: boolean
}

export interface SourceCursorPage<T> {
  items: T[]
  nextCursor: string | null
}

export interface SourceCommitPage extends SourceCursorPage<SourceCommit> {
  snapshotSequence: number
  workspaceVersion: number
  baselineCommit: string
  headCommit: string
}

export interface SourceCommitPair {
  baseCommit: string
  targetCommit: string
}

export interface SourceDiffFile {
  diffFileKey: string
  oldPath: string | null
  newPath: string | null
  changeType: 'ADDED' | 'MODIFIED' | 'DELETED' | 'RENAMED'
  contentAvailable: boolean
  binary: boolean
  reasonCode?: string | null
}

export interface SourceDiffPage extends SourceCursorPage<SourceDiffFile> {
  total: number
}

export interface SourceDiffLine {
  hunk: number
  kind: 'ADDED' | 'DELETED' | 'CONTEXT'
  oldLine: number | null
  newLine: number | null
  text: string
}

export interface SourceDiffContent extends SourceDiffFile {
  lines: SourceDiffLine[]
  nextCursor: string | null
  truncated: boolean
}

export type SourceAfterConfirm = 'NONE' | 'KB_STANDARD' | 'KB_AI_ENHANCED'

export interface SourceBaselineConfirmation {
  expectedHeadCommit: string
  expectedBaselineCommit: string
  expectedWorkspaceVersion: number
  afterConfirm: SourceAfterConfirm
}

export interface SourceBaselineConfirmationResult {
  confirmationId: string
  chainId: string | null
}

export type SourceAnalysisChainStatus =
  | 'PENDING_KB'
  | 'KB_RUNNING'
  | 'PENDING_REPORT'
  | 'REPORT_RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'BLOCKED'
  | 'SUPERSEDED'

export interface SourceAnalysisChainSummary {
  chainId: string
  status: SourceAnalysisChainStatus
}

export interface SourceAnalysisChain extends SourceAnalysisChainSummary {
  message: string | null
}
