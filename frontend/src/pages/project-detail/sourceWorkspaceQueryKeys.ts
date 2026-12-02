import type { SourceCommitPair } from '@/types/project/source-workspace'

export const sourceWorkspaceQueryKeys = {
  history: (projectId: string) => ['project-source-commits', projectId] as const,
  commits: (projectId: string, head: string | null, baseline: string | null) =>
    [...sourceWorkspaceQueryKeys.history(projectId), head, baseline] as const,
  diff: (projectId: string, pair: SourceCommitPair) =>
    ['project-source-diff', projectId, pair.baseCommit, pair.targetCommit] as const,
  diffContent: (projectId: string, pair: SourceCommitPair, fileKey: string) =>
    [...sourceWorkspaceQueryKeys.diff(projectId, pair), fileKey] as const,
  chain: (projectId: string, chainId: string | undefined) =>
    ['project-source-analysis-chain', projectId, chainId] as const
}
