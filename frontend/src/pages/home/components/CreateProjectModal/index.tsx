import { Form } from 'antd'

import { createProject } from '@/api/project/projects'
import { useSubmissionSession } from '@/hooks/useSubmissionSession'
import type { CreateProjectRequest, ProjectListItem } from '@/types/project'
import { feedback } from '@/utils/feedback'

import CreateProjectDialog from './CreateProjectDialog'

export type CreateProjectAction = 'configure-environment' | 'open-workbench'

interface CreateProjectModalProps {
  visible: boolean
  onCancel: () => void
  onCreated: (project: ProjectListItem, action: CreateProjectAction) => void
}

export default function CreateProjectModal({
  visible,
  onCancel,
  onCreated
}: CreateProjectModalProps) {
  const [form] = Form.useForm<CreateProjectRequest>()
  const submission = useSubmissionSession('create-project', visible)
  const isPending = submission.busy

  const handleCancel = () => {
    if (!isPending) onCancel()
  }

  const submitForm = (action: CreateProjectAction) => {
    void submission
      .run(async (isCurrent) => {
        const values = await form.validateFields()
        if (!isCurrent()) return
        const project = await createProject({
          name: values.name.trim(),
          description: values.description?.trim() || undefined,
          sourceArch: values.sourceArch,
          targetArch: values.targetArch
        })
        if (!isCurrent()) return
        feedback.success('项目创建成功')
        onCreated(project, action)
      })
      .catch((error: unknown) =>
        feedback.error(error instanceof Error ? error.message : '项目创建失败')
      )
  }

  return (
    <CreateProjectDialog
      visible={visible}
      form={form}
      isPending={isPending}
      onCancel={handleCancel}
      primaryLabel="创建并开始配置环境"
      onPrimary={() => submitForm('configure-environment')}
      onOpenWorkbench={() => submitForm('open-workbench')}
    />
  )
}
