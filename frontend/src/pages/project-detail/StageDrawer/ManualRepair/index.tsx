import { lazy, type ReactNode, Suspense, useContext, useRef, useState } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { Collapse, Flex } from 'antd'

import { MigrationHeaderSlot } from '../../MigrationRun/MigrationHeaderSlot'
import { isMigrationWorkspaceLocked } from '../../MigrationRun/runs'
import { ProjectOverviewContext } from '../../ProjectOverviewContext'
import { projectMigrationPath, projectViewPath } from '../../projectView'
import RecordViewTitle from '../components/RecordViewTitle'
import StageSurface from '../components/StageSurface'
import StageViewLoading from '../components/StageViewLoading'
import type { StageDrawerProps } from '../types'
import AiMigrationFlow from './AiMigrationFlow'
import ConfirmedRepairEntry from './ConfirmedRepairEntry'

import styles from './index.module.scss'

const MigrationRun = lazy(() => import('../../MigrationRun'))

export default function ManualRepair(props: StageDrawerProps) {
  const navigate = useNavigate()
  const { pathname, state } = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const [detailTitle, setDetailTitle] = useState<ReactNode>(null)
  const [headerSlot, setHeaderSlot] = useState<HTMLDivElement | null>(null)
  const refreshEntry = useRef<(() => void) | null>(null)
  const fromHistory = state?.fromMigrationHistory === true
  const overview = useContext(ProjectOverviewContext)?.data
  const source = overview?.currentContext.activeSourceRevision
  const sourceWorkspace = overview?.sourceWorkspace
  const baselineSourceId = sourceWorkspace?.baselineRevisionId ?? source?.id
  const sourceLocked = isMigrationWorkspaceLocked(sourceWorkspace?.state)
  const { projectId, migrationRunId, visible, onClose, onStageChange, onDirtyChange } = props
  const view = searchParams.get('view')
  const history = !migrationRunId && view === 'history'
  const openHistory = () => {
    if (migrationRunId && projectId) {
      void navigate(`${projectViewPath(projectId, 'workflow', 'manual')}?view=history`, {
        replace: fromHistory
      })
    } else {
      setSearchParams({ view: 'history' })
    }
  }
  const returningToHistory = fromHistory && Boolean(migrationRunId)
  const title = history ? (
    <RecordViewTitle
      backLabel="返回迁移修复"
      title="迁移修复 · 运行历史"
      onBack={() => void navigate(pathname, { replace: true })}
    />
  ) : returningToHistory ? (
    <RecordViewTitle backLabel="返回运行历史" title="迁移修复" onBack={openHistory} />
  ) : (
    'AI 迁移流程'
  )
  return (
    <StageSurface
      executionLogs
      visible={visible}
      onClose={onClose}
      title={detailTitle ?? title}
      panelTitleVisible
      refresh={
        !migrationRunId
          ? { label: '刷新迁移修复', onClick: () => refreshEntry.current?.() }
          : undefined
      }
      extra={<div ref={setHeaderSlot} className={styles.headerSlot} />}
      historyLabel="运行历史"
      onHistory={!history && !returningToHistory ? openHistory : undefined}
      styles={{
        header: { container: 'migration-header / inline-size' },
        body: migrationRunId
          ? { display: 'flex', flexDirection: 'column', overflowY: 'hidden' }
          : undefined
      }}
    >
      <MigrationHeaderSlot.Provider value={headerSlot}>
        {visible && projectId && migrationRunId ? (
          <Suspense fallback={<StageViewLoading description="正在打开迁移运行" />}>
            <MigrationRun
              key={`${projectId}:${migrationRunId}`}
              projectId={projectId}
              runId={migrationRunId}
              activeSourceId={baselineSourceId}
              readOnly={sourceLocked}
              workflowStages={props.workflowStages}
              onDirtyChange={onDirtyChange}
              onViewTitleChange={setDetailTitle}
            />
          </Suspense>
        ) : projectId && visible ? (
          <Flex className={styles.entry} gap={24} vertical>
            <AiMigrationFlow
              key={`${projectId}:${source?.id ?? ''}`}
              projectId={projectId}
              visible={visible}
              history={history}
              refreshRef={refreshEntry}
              onViewTitleChange={setDetailTitle}
              workflowStages={props.workflowStages}
              onStageChange={onStageChange}
              onOpenRun={(runId, review) =>
                void navigate(projectMigrationPath(projectId, runId, review))
              }
              confirmedRepairEntry={
                history ? null : (
                  <Collapse
                    className={styles.manualEntry}
                    ghost
                    items={[
                      {
                        key: 'manual',
                        label: '人工修复 · 已确认清单',
                        children: <ConfirmedRepairEntry key={projectId} {...props} />
                      }
                    ]}
                  />
                )
              }
            />
          </Flex>
        ) : null}
      </MigrationHeaderSlot.Provider>
    </StageSurface>
  )
}
