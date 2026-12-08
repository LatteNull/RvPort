import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Form } from 'antd'

import { updateProjectSourceFromGit, uploadProjectSourceArtifact } from '@/api/project/assets'
import { useSessionMutation } from '@/hooks/useSessionMutation'
import type { ProjectOverviewTask, UpdateProjectSourceFromGitRequest } from '@/types/project'
import { feedback } from '@/utils/feedback'

import { useProjectOverviewData } from '../../ProjectOverviewContext'
import { projectQueryKeys } from '../../queryKeys'
import { sourceWorkspaceQueryKeys } from '../../sourceWorkspaceQueryKeys'
import { useStageDraft } from '../components/useStageDraft'
import type { AssetsView, UploadValues } from './types'

function displayRepository(repositoryUrl: string) {
  if (!URL.canParse(repositoryUrl)) return undefined
  const { protocol, host, pathname } = new URL(repositoryUrl)
  return protocol === 'https:' || protocol === 'http:' ? `${host}${pathname}` : undefined
}

export function useAssetsDrawer(
  projectId: string | undefined,
  visible: boolean,
  onDirtyChange?: (dirty: boolean) => void
) {
  const [view, setView] = useState<AssetsView>('upload')
  const [isEditingSource, setIsEditingSource] = useState(false)
  const [submittedSourceMode, setSubmittedSourceMode] = useState<{
    mode: AssetsView
    projectId: string
    task?: ProjectOverviewTask
    gitInput?: { taskId: string; repository?: string; ref: string }
  }>()
  const [uploadForm] = Form.useForm<UploadValues>()
  const [gitForm] = Form.useForm<UpdateProjectSourceFromGitRequest>()
  const queryClient = useQueryClient()
  const {
    data: overview,
    isError,
    isFetching,
    isLoading,
    refetch
  } = useProjectOverviewData(projectId)
  const artifact = overview?.currentContext.activeSourceRevision ?? undefined
  const workspace = overview?.sourceWorkspace
  const isManaged = Boolean(workspace && workspace.state !== 'UNINITIALIZED')
  const canImport =
    workspace?.state === 'READY' ||
    workspace?.state === 'BASELINE_PENDING' ||
    (workspace?.state === 'UNINITIALIZED' && !artifact)
  const configuredSourceMode =
    overview?.project.sourceInputType === 'ARCHIVE'
      ? 'upload'
      : overview?.project.sourceInputType === 'GIT'
        ? 'git'
        : undefined
  const persistedSourceMode =
    artifact?.type === 'ARCHIVE' ? 'upload' : artifact?.type === 'GIT' ? 'git' : undefined
  const lockedSourceMode =
    configuredSourceMode ??
    persistedSourceMode ??
    (submittedSourceMode?.projectId === projectId ? submittedSourceMode?.mode : undefined)
  const sourceMode = lockedSourceMode ?? view
  const submittedTask =
    submittedSourceMode?.projectId === projectId ? submittedSourceMode?.task : undefined
  const submittedTaskObserved = Boolean(
    submittedTask && overview?.recentTasks.some((task) => task.id === submittedTask.id)
  )
  if (submittedTaskObserved && submittedSourceMode) {
    setSubmittedSourceMode({ ...submittedSourceMode, task: undefined })
  }
  const sourceTasks = (overview?.recentTasks ?? []).filter(
    (task) => task.type === 'SOURCE_GIT_SYNC'
  )
  if (submittedTask && !sourceTasks.some((task) => task.id === submittedTask.id))
    sourceTasks.unshift(submittedTask)
  const sourceTask = sourceTasks.sort(
    (left, right) =>
      (Date.parse(right.createdAt ?? '') || 0) - (Date.parse(left.createdAt ?? '') || 0)
  )[0]
  const isImportPending = Boolean(
    sourceTask && ['PENDING', 'QUEUED', 'RUNNING'].includes(sourceTask.status)
  )
  const submittedGitInput =
    submittedSourceMode?.projectId === projectId ? submittedSourceMode?.gitInput : undefined
  const gitSyncInput = submittedGitInput?.taskId === sourceTask?.id ? submittedGitInput : undefined
  const isEditing = canImport && !isImportPending && (isEditingSource || !artifact)
  const files = Form.useWatch('file', { form: uploadForm, preserve: true }) as
    UploadValues['file'] | undefined
  const gitValues = Form.useWatch([], { form: gitForm, preserve: true }) as
    Partial<UpdateProjectSourceFromGitRequest> | undefined
  useStageDraft(
    {
      files: files?.map((file) => file.uid) ?? [],
      repositoryUrl: gitValues?.repositoryUrl ?? '',
      ref: gitValues?.ref ?? '',
      username: gitValues?.username ?? '',
      accessToken: gitValues?.accessToken ?? ''
    },
    { files: [], repositoryUrl: '', ref: '', username: '', accessToken: '' },
    visible && isEditing,
    onDirtyChange
  )

  const setSourceMode = (mode: AssetsView) => {
    if (!lockedSourceMode) setView(mode)
  }
  const resetSourceInput = () => {
    uploadForm.resetFields()
    gitForm.resetFields()
    setView(lockedSourceMode ?? 'upload')
    setIsEditingSource(false)
  }
  const { isPending: isUploading, mutateAsync: handleUpload } = useSessionMutation({
    sessionKey: `upload-source:${projectId}`,
    active: visible,
    mutationFn: (values: UploadValues) => {
      const file = values.file[0]?.originFileObj
      if (!file) throw new Error('请选择源码压缩包')
      return uploadProjectSourceArtifact(projectId ?? '', { file })
    },
    onSuccess: (uploadedArtifact) => {
      if (projectId) {
        setSubmittedSourceMode({ mode: 'upload', projectId })
        void Promise.all([
          queryClient.invalidateQueries({ queryKey: projectQueryKeys.overview(projectId) }),
          queryClient.invalidateQueries({ queryKey: sourceWorkspaceQueryKeys.history(projectId) })
        ])
      }
      resetSourceInput()
      if (isManaged && uploadedArtifact.id === workspace?.headRevisionId) {
        feedback.success('源码内容无变化，未新增提交')
      } else {
        feedback.success(isManaged ? '源码已提交，请确认分析基线' : '源码已导入并建立初始基线')
      }
    }
  })
  const { isPending: isUpdatingGit, mutateAsync: handleGitUpdate } = useSessionMutation({
    sessionKey: `git-source:${projectId}`,
    active: visible,
    mutationFn: (values: UpdateProjectSourceFromGitRequest) =>
      updateProjectSourceFromGit(projectId ?? '', {
        ...values,
        ref: values.ref.trim(),
        repositoryUrl: values.repositoryUrl.trim(),
        username: values.username?.trim() || undefined
      }),
    onSuccess: (task, values) => {
      if (projectId) {
        setSubmittedSourceMode({
          mode: 'git',
          projectId,
          task,
          gitInput: {
            taskId: task.id,
            repository: displayRepository(values.repositoryUrl.trim()),
            ref: values.ref.trim()
          }
        })
      }
      setView('git')
      setIsEditingSource(false)
      gitForm.setFieldValue('accessToken', undefined)
    }
  })
  return {
    artifact,
    workspace,
    canImport,
    gitForm,
    handleGitUpdate,
    handleUpload,
    isError,
    isFetching,
    isLoading,
    isUpdatingGit,
    isUploading,
    isEditing,
    isImportPending,
    sourceTask,
    gitSyncInput,
    lockedSourceMode,
    refetch,
    setSourceMode,
    startSourceUpdate: () => setIsEditingSource(true),
    resetSourceInput,
    uploadForm,
    view: sourceMode
  }
}
