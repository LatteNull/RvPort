import ShortIdentifier from '@/components/ShortIdentifier'
import type { ProjectAutomatedTest } from '@/types/project'
import { formatDateTimeRange } from '@/utils/display'

import RunRecordSummary from '../../components/RunRecordSummary'
import { TaskLogPanel } from '../../components/TaskLogPanel'
import { renderTestStatusTag } from '../presentation'

import styles from '../index.module.scss'
export default function TestRecordDetail({
  test,
  onTaskCompleted
}: {
  test: ProjectAutomatedTest
  onTaskCompleted: () => void
}) {
  const counts = [
    { label: '通过', value: test.passedCount },
    { label: '失败', value: test.failedCount },
    { label: '跳过', value: test.skippedCount }
  ].filter((field) => field.value != null)
  return (
    <div className={styles.root}>
      <RunRecordSummary
        title="测试概要"
        fields={[
          { label: '测试状态', value: renderTestStatusTag(test.status) },
          ...counts,
          { label: '执行时间', value: formatDateTimeRange(test) },
          {
            label: '源码版本',
            value: test.sourceRevisionId && <ShortIdentifier value={test.sourceRevisionId} />
          },
          { label: '退出码', value: test.exitCode },
          { label: '测试记录 ID', value: test.id },
          { label: '测试目录', value: test.workingDirectory }
        ]}
      />
      <TaskLogPanel
        ariaLabel="测试日志"
        className={styles.logSection}
        editorClassName={styles.logEditor}
        status={test.status}
        taskId={test.taskId}
        title="测试日志"
        onTaskCompleted={onTaskCompleted}
      />
    </div>
  )
}
