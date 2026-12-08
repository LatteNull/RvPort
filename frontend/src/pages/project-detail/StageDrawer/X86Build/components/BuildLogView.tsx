import { Tag } from 'antd'

import ShortIdentifier from '@/components/ShortIdentifier'
import type { ProjectBuildValidation } from '@/types/project'
import { formatDateTimeRange, getTaskStatusPresentation } from '@/utils/display'

import RunRecordSummary from '../../components/RunRecordSummary'
import { TaskLogPanel } from '../../components/TaskLogPanel'
import { BitcodeResult } from './BitcodeResult'

import styles from '../index.module.scss'
function taskStatusTag(status: ProjectBuildValidation['status']) {
  const { color, label } = getTaskStatusPresentation(status)
  return (
    <Tag className={styles.statusTag} color={color}>
      {label}
    </Tag>
  )
}
export default function BuildLogView({
  build,
  onTaskCompleted
}: {
  build: ProjectBuildValidation
  onTaskCompleted: () => void
}) {
  return (
    <div className={styles.logContent}>
      <RunRecordSummary
        title="构建概要"
        fields={[
          { label: '构建状态', value: taskStatusTag(build.status) },
          { label: '执行时间', value: formatDateTimeRange(build) },
          {
            label: '源码版本',
            value: build.sourceRevisionId && <ShortIdentifier value={build.sourceRevisionId} />
          },
          { label: '退出码', value: build.exitCode },
          { label: '构建记录 ID', value: build.id },
          { label: '构建目录', value: build.workingDirectory }
        ]}
      />
      <BitcodeResult build={build} />
      <TaskLogPanel
        ariaLabel="x86 构建日志"
        className={`${styles.section} ${styles.logSection}`}
        editorClassName={styles.logEditor}
        status={build.status}
        taskId={build.taskId}
        title="构建日志"
        onTaskCompleted={onTaskCompleted}
      />
    </div>
  )
}
