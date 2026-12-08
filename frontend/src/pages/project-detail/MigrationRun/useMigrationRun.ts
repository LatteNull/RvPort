import { useEffect, useState } from 'react'
import { skipToken, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'

import { getAiMigrationArtifactContent, getAiMigrationRun } from '@/api/project/ai-migration'
import { getProjectTask } from '@/api/project/build-validation'
import { cancelProjectTask } from '@/api/project/task'
import { useSessionMutation } from '@/hooks/useSessionMutation'
import type { AiMigrationArtifactKind, AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask } from '@/types/project/task'

import { useProjectTaskEventsConnected } from '../projectTaskEventConnection'
import { projectQueryKeys as keys } from '../queryKeys'
import { findMigrationArtifact, isActiveMigration } from './runs'

export function accessStatus(error: unknown) {
  return isAxiosError(error) ? error.response?.status : undefined
}

export function useMigrationRun(projectId: string, runId: string) {
  const client = useQueryClient()
  const [cancelError, setCancelError] = useState<string>()
  const connected = useProjectTaskEventsConnected(projectId)
  const runQuery = useQuery({
    queryKey: keys.aiMigrationRun(projectId, runId),
    queryFn: async () => {
      const run = await getAiMigrationRun(runId)
      return run.projectId === projectId && run.id === runId ? run : null
    },
    retry: false,
    refetchInterval: (query) =>
      !connected && isActiveMigration(query.state.data?.status) ? 15000 : false
  })
  const run = runQuery.data ?? undefined
  const task = useQuery({
    queryKey: keys.aiMigrationTask(projectId, run?.taskId),
    queryFn: async () => {
      const detail = await getProjectTask(run!.taskId!, { suppressErrorToast: true })
      return detail.id === run?.taskId && detail.projectId === projectId ? detail : null
    },
    enabled: Boolean(run?.taskId),
    retry: false,
    refetchInterval: (query) =>
      !connected && isActiveMigration(query.state.data?.status ?? run?.status) ? 15000 : false
  })
  // 任务提前完成时仍等运行确认产物，迟到的执行事件不能覆盖终态。
  const status =
    run && (isActiveMigration(run.status) ? (task.data?.status ?? run.status) : run.status)
  const awaitingRun =
    connected &&
    isActiveMigration(run?.status) &&
    Boolean(task.data && !isActiveMigration(task.data.status))
  const refetchRun = runQuery.refetch
  useEffect(() => {
    if (!awaitingRun) return
    const timer = window.setInterval(() => void refetchRun({ cancelRefetch: false }), 15000)
    return () => window.clearInterval(timer)
  }, [awaitingRun, refetchRun])
  const refresh = () => {
    void runQuery.refetch()
    if (run?.taskId) void task.refetch()
  }
  const canCancel = Boolean(
    task.data && isActiveMigration(status) && isActiveMigration(task.data.status)
  )
  const cancelTaskId = canCancel ? task.data?.id : undefined
  const cancellation = useSessionMutation({
    sessionKey: `migration-cancel:${projectId}:${runId}`,
    active: Boolean(run),
    mutationFn: (taskId: string) => cancelProjectTask(taskId, { suppressErrorToast: true }),
    onMutate: () => setCancelError(undefined),
    onSuccess: (updated, taskId) => {
      if (updated.id === taskId && updated.projectId === projectId) {
        client.setQueryData<ProjectTask>(keys.aiMigrationTask(projectId, taskId), (current) =>
          current && !isActiveMigration(current.status) ? current : updated
        )
      }
      void client.invalidateQueries({ queryKey: keys.aiMigrations(projectId) })
    },
    onError: (error) => {
      setCancelError(
        accessStatus(error) === 403 ? '没有权限中断此迁移。' : '中断请求失败，请重试。'
      )
      refresh()
    }
  })
  return {
    connected,
    runQuery,
    run,
    task,
    status,
    refresh,
    cancelError: isActiveMigration(status) ? cancelError : undefined,
    cancelling: cancellation.isPending,
    cancel: cancelTaskId ? () => cancellation.mutate(cancelTaskId) : undefined
  }
}

export function useMigrationArtifact(
  projectId: string,
  run: AiMigrationRun | undefined,
  kind: AiMigrationArtifactKind
) {
  const artifact = findMigrationArtifact(run, kind)
  const runId = run?.id ?? ''
  const query = useQuery({
    queryKey: keys.aiMigrationArtifact(projectId, runId, kind, artifact?.id),
    queryFn: artifact
      ? () => getAiMigrationArtifactContent(runId, kind, artifact.version)
      : skipToken,
    enabled: run?.status === 'SUCCEEDED' && Boolean(artifact),
    retry: false
  })
  return { ...query, available: Boolean(artifact) }
}
