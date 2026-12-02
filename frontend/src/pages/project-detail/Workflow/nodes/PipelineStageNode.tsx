import { memo, useContext } from 'react'
import {
  ApartmentOutlined,
  BuildOutlined,
  CheckCircleOutlined,
  ClockCircleOutlined,
  CodeOutlined,
  DatabaseOutlined,
  DesktopOutlined,
  ExclamationCircleFilled,
  ExperimentOutlined,
  FileSearchOutlined,
  FundOutlined,
  HddOutlined,
  InboxOutlined,
  LoadingOutlined,
  PlayCircleOutlined,
  RadarChartOutlined,
  RightOutlined,
  SettingOutlined,
  SwapOutlined,
  ToolOutlined
} from '@ant-design/icons'
import { Handle, type Node, type NodeProps, Position } from '@xyflow/react'
import { Tooltip } from 'antd'

import { supplementalAnalysisIds } from '../canvasLayout'
import type { WorkflowStageStatus } from '../topology'
import { WorkflowInspectionContext } from '../WorkflowInspectionContext'

import styles from './node.module.scss'

export interface PipelineStageData extends Record<string, unknown> {
  flowBlocked: boolean
  executing?: boolean
  focused: boolean
  recommended?: boolean
  selected?: boolean
  relationshipFocused?: boolean
  hint: string
  title: string
  titleOnly: boolean
  actionLabel?: string
  status: WorkflowStageStatus
  onOpen?: (id: string) => void
}

export type PipelineStageNodeType = Node<PipelineStageData, 'pipeline-stage'>

const statusIcon = {
  done: CheckCircleOutlined,
  running: LoadingOutlined,
  pending: ClockCircleOutlined,
  blocked: ExclamationCircleFilled
}

const stageIcon = {
  project: SettingOutlined,
  assets: CodeOutlined,
  kb: DatabaseOutlined,
  report: FileSearchOutlined,
  manual: ToolOutlined,
  env: DesktopOutlined,
  'x86-build': HddOutlined,
  'rv-dependency-analysis': ApartmentOutlined,
  'memory-order-analysis': RadarChartOutlined,
  'floating-point-analysis': RadarChartOutlined,
  build: BuildOutlined,
  test: ExperimentOutlined,
  'test-comparison': SwapOutlined,
  'performance-optimization': FundOutlined,
  archive: InboxOutlined
}

function PipelineStageNodeComponent({ id, data }: NodeProps<PipelineStageNodeType>) {
  const inspectedNeighbors = useContext(WorkflowInspectionContext)
  const Icon = stageIcon[id as keyof typeof stageIcon]
  const archive = id === 'archive'
  const reportAction = id === 'report' && !!data.actionLabel
  const Status = reportAction
    ? PlayCircleOutlined
    : (statusIcon[data.status] ?? ClockCircleOutlined)
  const unavailable = id === 'performance-optimization'
  const showStatusIcon =
    !archive &&
    !unavailable &&
    id !== 'test-comparison' &&
    !(data.status === 'pending' && (id === 'manual' || id === 'test') && data.actionLabel)
  const actionLabel = data.actionLabel

  return (
    <div
      aria-current={data.focused ? 'step' : undefined}
      aria-label={
        data.focused ? `${data.recommended ? '建议下一步' : '当前阶段'}：${data.title}` : undefined
      }
      className={styles.stageNode}
      data-archive={archive || undefined}
      data-assessment-source={
        supplementalAnalysisIds.some((stageId) => stageId === id) || undefined
      }
      data-unavailable={unavailable || undefined}
      data-current-stage={data.focused || undefined}
      data-neighbor-highlight={inspectedNeighbors.has(id) || undefined}
      data-flow-blocked={data.flowBlocked || undefined}
      data-executing={data.executing || undefined}
      data-relationship-focused={data.relationshipFocused || undefined}
      data-report-ready={reportAction || undefined}
      data-selected={data.selected || undefined}
      data-status={data.status}
      data-title-only={data.titleOnly || undefined}
    >
      <div className={styles.stageContent}>
        <span className={styles.stageIcon} aria-hidden>
          {Icon ? <Icon /> : null}
        </span>
        <div className={styles.content}>
          <div className={styles.titleRow}>
            <strong className={styles.title}>{data.title}</strong>
            {data.recommended ? <span className={styles.recommendation}>建议下一步</span> : null}
          </div>
          {!data.titleOnly ? (
            <div className={styles.stageDetails}>
              <Tooltip title={data.hint} mouseEnterDelay={0.15}>
                <span className={styles.stageHint}>
                  {showStatusIcon ? <Status aria-hidden /> : null}
                  <span>{data.hint}</span>
                </span>
              </Tooltip>
              {actionLabel && data.onOpen ? (
                <button
                  className={`nodrag nopan ${styles.stageAction}`}
                  data-primary={reportAction || undefined}
                  type="button"
                  aria-label={
                    id === 'test'
                      ? `${data.title}：${actionLabel}`
                      : reportAction || id === 'manual'
                        ? actionLabel
                        : `${actionLabel}${data.title}`
                  }
                  onClick={(event) => {
                    event.stopPropagation()
                    data.onOpen?.(id)
                  }}
                >
                  {actionLabel}
                </button>
              ) : null}
            </div>
          ) : null}
        </div>
        {archive ? <RightOutlined className={styles.archiveArrow} aria-hidden /> : null}
      </div>
      <Handle className={styles.stageHandle} type="source" position={Position.Right} />
      {id === 'x86-build' ? (
        <Handle
          id="enhancement"
          className={styles.stageHandle}
          type="source"
          position={Position.Right}
          style={{ top: 30 }}
        />
      ) : null}
      {reportAction ? <span className={styles.readyPort} aria-hidden /> : null}
      <Handle className={styles.stageHandle} type="target" position={Position.Left} />
      <Handle id="top" className={styles.stageHandle} type="source" position={Position.Top} />
      <Handle id="top" className={styles.stageHandle} type="target" position={Position.Top} />
      <Handle id="bottom" className={styles.stageHandle} type="source" position={Position.Bottom} />
      <Handle id="bottom" className={styles.stageHandle} type="target" position={Position.Bottom} />
    </div>
  )
}

export const PipelineStageNode = memo(PipelineStageNodeComponent)
