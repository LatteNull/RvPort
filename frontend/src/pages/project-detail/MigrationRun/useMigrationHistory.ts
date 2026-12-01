import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'

import {
  getAiMigrationHistory,
  getAiMigrationRepoFile,
  rollbackAiMigration
} from '@/api/project/ai-migration'
import { useSessionMutation } from '@/hooks/useSessionMutation'
import type { AiMigrationRollbackRequest, AiMigrationRun } from '@/types/project/ai-migration'

import { assessmentReviewQueryKeys } from '../assessmentReviewQueryKeys'
import { projectQueryKeys as keys } from '../queryKeys'
import { isActiveMigration } from './runs'

export function useMigrationHistory(projectId: string, run: AiMigrationRun, path: string) {
  const client = useQueryClient()
  const [selected, select] = useState<string>()
  const [error, setError] = useState<string>()
  const [rolledBack, setRolledBack] = useState(false)
  const history = useQuery({
    queryKey: [...keys.aiMigrationHistory(projectId, run.id), run.status],
    queryFn: ({ signal }) => getAiMigrationHistory(run.id, signal),
    retry: false
  })
  const entry =
    history.data?.find((item) => item.hash === selected) ??
    history.data?.find((item) => item.current) ??
    history.data?.[0]
  const normalizedPath = path.replaceAll('\\', '/')
  const safePath =
    Boolean(path) &&
    !/^(?:\/|[a-z]:)/i.test(normalizedPath) &&
    normalizedPath.split('/').every((part) => part.trim() && part !== '..')
  const file = useQuery({
    queryKey: keys.aiMigrationRepoFile(projectId, run.id, path, entry?.hash),
    queryFn: ({ signal }) =>
      getAiMigrationRepoFile(run.id, `source/${normalizedPath}`, entry!.hash, signal),
    enabled: safePath && Boolean(entry),
    retry: false
  })
  const rollback = useSessionMutation({
    sessionKey: `migration-rollback:${projectId}:${run.id}`,
    active: !isActiveMigration(run.status),
    mutationFn: (body: AiMigrationRollbackRequest) => rollbackAiMigration(run.id, body),
    onMutate: () => {
      setError(undefined)
      setRolledBack(false)
    },
    onSuccess: async (response) => {
      select(response.head)
      setRolledBack(true)
      await Promise.all([
        client.invalidateQueries({ queryKey: keys.aiMigrations(projectId) }),
        client.invalidateQueries({ queryKey: keys.aiMigrationArtifacts(projectId, run.id) }),
        client.invalidateQueries({ queryKey: keys.overview(projectId) }),
        client.invalidateQueries({ queryKey: assessmentReviewQueryKeys.project(projectId) }),
        client.invalidateQueries({ queryKey: assessmentReviewQueryKeys.reports() })
      ])
    },
    onError: (failure) =>
      setError(
        isAxiosError(failure) && failure.response?.status === 403
          ? '没有权限回滚此运行。'
          : '回滚未完成，请刷新历史并核对当前版本后重试。'
      )
  })
  return { history, entry, select, file, safePath, rollback, error, rolledBack }
}
