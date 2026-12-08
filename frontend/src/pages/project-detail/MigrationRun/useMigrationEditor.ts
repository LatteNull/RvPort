import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'

import {
  getAiMigrationEditor,
  getAiMigrationEditorFile,
  getAiMigrationManualCommits,
  saveAiMigrationEdits
} from '@/api/project/ai-migration'
import type { ApiErrorResponse } from '@/types'
import type { AiMigrationEdit, AiMigrationSavedCommit } from '@/types/project/ai-migration'

import { projectQueryKeys as keys } from '../queryKeys'

export function editorError(error: unknown) {
  const payload = isAxiosError<ApiErrorResponse>(error) ? error.response?.data : undefined
  return payload?.error ?? payload
}

function conflictHead(details: unknown) {
  if (details && typeof details === 'object' && 'currentCommit' in details) {
    return typeof details.currentCommit === 'string' ? details.currentCommit : undefined
  }
}

export function useEditorFile(projectId: string, runId: string, ref: string, path: string) {
  return useQuery({
    queryKey: keys.aiMigrationEditorFile(projectId, runId, ref, path),
    queryFn: ({ signal }) => getAiMigrationEditorFile(runId, ref, path, signal),
    enabled: Boolean(ref && path),
    staleTime: Infinity,
    retry: false
  })
}

export function useMigrationEditor(
  projectId: string,
  runId: string,
  onDirtyChange?: (dirty: boolean) => void
) {
  const client = useQueryClient()
  const [pinnedBase, setPinnedBase] = useState<string>()
  const [drafts, setDrafts] = useState(new Map<string, string>())
  const [saved, setSaved] = useState<AiMigrationSavedCommit>()
  const workspace = useQuery({
    queryKey: keys.aiMigrationEditor(projectId, runId),
    queryFn: ({ signal }) => getAiMigrationEditor(runId, signal),
    staleTime: Infinity,
    refetchOnMount: 'always',
    retry: false
  })
  const head = workspace.data?.head
  const manualCommits = useQuery({
    queryKey: keys.aiMigrationManualCommits(projectId, runId, head),
    queryFn: ({ signal }) => getAiMigrationManualCommits(runId, signal),
    enabled: Boolean(head && head !== workspace.data?.aiCommit && head !== saved?.commit),
    retry: false
  })
  const manualHead =
    head && (head === saved?.commit || manualCommits.data?.some((entry) => entry.hash === head))
      ? head
      : undefined
  const base = pinnedBase ?? workspace.data?.head ?? ''
  const dirty = drafts.size > 0
  useEffect(() => onDirtyChange?.(dirty), [dirty, onDirtyChange])
  useEffect(() => () => onDirtyChange?.(false), [onDirtyChange])

  const save = useMutation({
    mutationFn: ({ base, changes }: { base: string; changes: AiMigrationEdit[] }) =>
      saveAiMigrationEdits(runId, base, changes),
    onError: async (reason) => {
      const error = editorError(reason)
      if (error?.code === 'AI_MIGRATION_EDITOR_CONFLICT' && !conflictHead(error.details)) {
        await workspace.refetch()
      }
    },
    onSuccess: (result, { changes }) => {
      void client.invalidateQueries({ queryKey: keys.aiMigrationHistory(projectId, runId) })
      for (const { path, content } of changes) {
        client.setQueryData(
          keys.aiMigrationEditorFile(projectId, runId, result.commit, path),
          content
        )
      }
      client.setQueryData(keys.aiMigrationEditor(projectId, runId), {
        ...workspace.data!,
        head: result.commit
      })
      setPinnedBase(result.commit)
      setSaved(result)
      setDrafts(new Map())
    }
  })
  const update = (path: string, content: string, original: string) => {
    setPinnedBase(base)
    setDrafts((previous) => {
      const next = new Map(previous)
      if (content === original) next.delete(path)
      else next.set(path, content)
      return next
    })
  }
  const publish = () => {
    if (!dirty || !base || save.isPending) return
    save.mutate({ base, changes: Array.from(drafts, ([path, content]) => ({ path, content })) })
  }
  const error = editorError(save.error)
  const refreshedHead = workspace.data?.head
  const latestCommit =
    error?.code === 'AI_MIGRATION_EDITOR_CONFLICT'
      ? conflictHead(error.details) || (refreshedHead !== base ? refreshedHead : undefined)
      : undefined
  const continueFromLatest = () => {
    if (!latestCommit) return
    setPinnedBase(latestCommit)
    save.reset()
  }

  return {
    workspace,
    base,
    drafts,
    update,
    publish,
    save,
    saved,
    manualHead,
    latestCommit,
    continueFromLatest
  }
}
