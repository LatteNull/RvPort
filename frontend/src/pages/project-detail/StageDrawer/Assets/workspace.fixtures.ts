import type { SourceWorkspace } from '@/types/project/source-workspace'

export const uninitializedWorkspace: SourceWorkspace = {
  state: 'UNINITIALIZED',
  workspaceVersion: null,
  initialCommit: null,
  baselineCommit: null,
  headCommit: null,
  baselineRevisionId: null,
  headRevisionId: null,
  pendingCommitCount: 0,
  canConfirmBaseline: false,
  canStartAnalysis: false,
  canGenerateReport: false,
  reason: null,
  analysisChain: null
}
