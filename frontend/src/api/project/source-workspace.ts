import type {
  SourceAnalysisChain,
  SourceBaselineConfirmation,
  SourceBaselineConfirmationResult,
  SourceCommitPage,
  SourceCommitPair,
  SourceDiffContent,
  SourceDiffPage
} from '@/types/project/source-workspace'

import request from '../request'

const workspaceUrl = (projectId: string) => `/projects/${projectId}/source-workspace`
const writeConfig = (key: string) => ({ headers: { 'Idempotency-Key': key } })
const sourceReadTimeout = 45_000

export function listSourceCommits(projectId: string, cursor: string | null, signal?: AbortSignal) {
  return request.get<SourceCommitPage>(`${workspaceUrl(projectId)}/commits`, {
    params: { cursor, limit: 20 },
    signal
  })
}

export function listSourceDiffFiles(
  projectId: string,
  pair: SourceCommitPair,
  cursor: string | null,
  signal?: AbortSignal
) {
  return request.get<SourceDiffPage>(`${workspaceUrl(projectId)}/diff`, {
    params: { ...pair, cursor, limit: 100 },
    signal,
    timeout: sourceReadTimeout
  })
}

export function getSourceDiffContent(
  projectId: string,
  pair: SourceCommitPair,
  fileKey: string,
  cursor: string | null,
  signal?: AbortSignal
) {
  return request.get<SourceDiffContent>(
    `${workspaceUrl(projectId)}/diff/${encodeURIComponent(fileKey)}`,
    { params: { ...pair, cursor, limit: 200 }, signal, timeout: sourceReadTimeout }
  )
}

export function initializeSourceWorkspace(projectId: string, revisionId: string, key: string) {
  return request.post(
    `${workspaceUrl(projectId)}/initialize`,
    { expectedSourceRevisionId: revisionId },
    writeConfig(key)
  )
}

export function confirmSourceBaseline(
  projectId: string,
  body: SourceBaselineConfirmation,
  key: string
) {
  return request.post<SourceBaselineConfirmationResult>(
    `${workspaceUrl(projectId)}/baseline-confirmations`,
    body,
    writeConfig(key)
  )
}

export function getSourceAnalysisChain(projectId: string, chainId: string, signal?: AbortSignal) {
  return request.get<SourceAnalysisChain>(
    `${workspaceUrl(projectId)}/analysis-chains/${encodeURIComponent(chainId)}`,
    { signal }
  )
}
