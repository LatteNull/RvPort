import { useQuery } from '@tanstack/react-query'

import { getProjectTask } from '@/api/project/build-validation'

import { assessmentReviewQueryKeys } from '../../assessmentReviewQueryKeys'
import { TaskLogPanel } from './TaskLogPanel'
import type { ExecutionLogSource } from './useExecutionLogView'

export default function ExecutionLogDetail({
  taskId,
  status,
  stream,
  diagnostic,
  onRefresh,
  detached
}: ExecutionLogSource & { detached?: boolean }) {
  // The overview may switch to results while the reader is still viewing this task.
  const task = useQuery({
    queryKey: assessmentReviewQueryKeys.task(taskId),
    queryFn: () => getProjectTask(taskId),
    enabled: Boolean(detached)
  })
  return (
    <TaskLogPanel
      ariaLabel="完整执行日志"
      className=""
      editorClassName=""
      status={(detached ? task.data?.status : undefined) ?? status ?? ''}
      taskId={taskId}
      title="执行日志"
      variant="detail"
      diagnostic={diagnostic}
      stream={stream}
      onTaskCompleted={onRefresh}
    />
  )
}
