import { useQuery } from '@tanstack/react-query'

import { getProjectAiMigrations } from '@/api/project/ai-migration'
import type { PageResponse } from '@/types'
import type { AiMigrationArtifactKind, AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask } from '@/types/project/task'

import { projectQueryKeys as keys } from '../queryKeys'

export function isActiveMigration(status?: string) {
  return status === 'PENDING' || status === 'QUEUED' || status === 'RUNNING'
}

export function hasMigrationArtifact(run: AiMigrationRun, kind: AiMigrationArtifactKind) {
  const type = kind === 'diff' ? 'MIGRATION_DIFF' : 'MIGRATION_RESULT'
  return run.artifacts.some((artifact) => artifact.artifactType === type)
}

export function migrationEntry(run: AiMigrationRun) {
  if (isActiveMigration(run.status)) {
    return { hint: 'AI 迁移中', actionLabel: '查看进度' }
  }
  if (run.status === 'SUCCEEDED') {
    const hint = hasMigrationArtifact(run, 'diff') ? '补丁已生成' : '迁移任务已完成'
    return { hint, actionLabel: '查看结果' }
  }
  const hint =
    run.status === 'TIMEOUT' ? '迁移超时' : run.status === 'CANCELLED' ? '迁移已取消' : '迁移失败'
  return { hint, actionLabel: '查看运行' }
}

async function findRun(
  projectId: string,
  signal: AbortSignal | undefined,
  match: (run: AiMigrationRun) => boolean,
  prefer: (run: AiMigrationRun) => boolean,
  firstPage = 0
) {
  let latest: AiMigrationRun | undefined
  for (let page = firstPage; ; page++) {
    const response = await getProjectAiMigrations(projectId, page, signal)
    const matches = response.items.filter((run) => run.projectId === projectId && match(run))
    latest ??= matches[0]
    const preferred = matches.find(prefer)
    if (preferred) return preferred
    if (response.items.length === 0 || (page + 1) * response.pageSize >= response.total)
      return latest
  }
}

export function useCurrentMigration(
  projectId: string,
  sourceId: string | undefined,
  firstPage: PageResponse<AiMigrationRun> | undefined,
  enabled: boolean
) {
  const matches = firstPage?.items.filter(
    (run) => run.projectId === projectId && run.sourceRevisionId === sourceId
  )
  const active = matches?.find((run) => isActiveMigration(run.status))
  const searchOlderPages = Boolean(
    enabled &&
    sourceId &&
    !active &&
    firstPage?.items.length &&
    firstPage.total > firstPage.pageSize
  )
  const older = useQuery({
    queryKey: keys.aiMigrationCurrent(projectId, sourceId),
    queryFn: async ({ signal }) =>
      (await findRun(
        projectId,
        signal,
        (run) => run.sourceRevisionId === sourceId,
        (run) => isActiveMigration(run.status),
        1
      )) ?? null,
    enabled: searchOlderPages
  })
  const olderRun = searchOlderPages ? older.data : undefined
  return {
    run: active ?? (isActiveMigration(olderRun?.status) ? olderRun : (matches?.[0] ?? olderRun)),
    isLoading: searchOlderPages && older.isLoading,
    isError: searchOlderPages && older.isError
  }
}

export async function createdMigrationId(task: ProjectTask, projectId: string) {
  if (task.projectId !== projectId) return undefined
  if (task.resource?.type === 'ai_migration_run' && typeof task.resource.id === 'string') {
    return task.resource.id || undefined
  }
  return (
    await findRun(
      projectId,
      undefined,
      (run) => run.taskId === task.id,
      () => true
    )
  )?.id
}
