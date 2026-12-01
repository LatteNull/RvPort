import { lazy, Suspense, useContext } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { Button, Collapse, Flex } from 'antd'

import { ProjectOverviewContext } from '../../ProjectOverviewContext'
import {
  migrationReviewHistoryState,
  projectMigrationPath,
  projectViewPath
} from '../../projectView'
import AiMigration from '../AiMigration'
import StageSurface from '../components/StageSurface'
import StageViewLoading from '../components/StageViewLoading'
import type { StageDrawerProps } from '../types'
import ConfirmedRepairEntry from './ConfirmedRepairEntry'

import styles from './index.module.scss'

const MigrationRun = lazy(() => import('../../MigrationRun'))

export default function ManualRepair(props: StageDrawerProps) {
  const navigate = useNavigate()
  const { state } = useLocation()
  const fromHistory = state?.fromMigrationHistory === true
  const source = useContext(ProjectOverviewContext)?.data?.currentContext.activeSourceRevision
  const { projectId, migrationRunId, visible, onClose, onStageChange, onDirtyChange } = props
  const openHistory = () => {
    if (projectId)
      void navigate(projectViewPath(projectId, 'workflow', 'manual'), { replace: fromHistory })
  }
  return (
    <StageSurface
      visible={visible}
      onClose={onClose}
      title="迁移修复"
      panelTitleVisible
      extra={
        migrationRunId ? (
          <Button onClick={openHistory}>{fromHistory ? '返回运行历史' : '运行历史'}</Button>
        ) : undefined
      }
      styles={
        migrationRunId
          ? { body: { display: 'flex', flexDirection: 'column', overflow: 'hidden' } }
          : undefined
      }
    >
      {visible && projectId && migrationRunId ? (
        <Suspense fallback={<StageViewLoading description="正在打开迁移运行" />}>
          <MigrationRun
            key={`${projectId}:${migrationRunId}`}
            projectId={projectId}
            runId={migrationRunId}
            activeSourceId={source?.id}
            workflowStages={props.workflowStages}
            onDirtyChange={onDirtyChange}
          />
        </Suspense>
      ) : projectId && visible ? (
        <Flex className={styles.entry} gap={24} vertical>
          <AiMigration
            key={`${projectId}:${source?.id ?? ''}`}
            projectId={projectId}
            visible={visible}
            onStageChange={onStageChange}
            onOpenRun={(runId, review) =>
              void navigate(projectMigrationPath(projectId, runId, review), {
                state: review ? migrationReviewHistoryState : undefined
              })
            }
          />
          <Collapse
            className={styles.manualEntry}
            ghost
            items={[
              {
                key: 'manual',
                label: '人工修复 · 结果评估确认清单',
                children: <ConfirmedRepairEntry key={projectId} {...props} />
              }
            ]}
          />
        </Flex>
      ) : null}
    </StageSurface>
  )
}
