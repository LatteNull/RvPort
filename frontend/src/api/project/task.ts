import type { ProjectTask } from '@/types/project/task'

import request from '../request'
export function cancelProjectTask(taskId: string, config?: { suppressErrorToast?: boolean }) {
  const path = `/tasks/${encodeURIComponent(taskId)}/cancel`
  return config
    ? request.post<ProjectTask>(path, undefined, config)
    : request.post<ProjectTask>(path)
}
