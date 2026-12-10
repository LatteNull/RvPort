import {
  type FocusEventHandler,
  type KeyboardEventHandler,
  type MouseEventHandler,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState
} from 'react'
import {
  Background,
  BackgroundVariant,
  type NodeMouseHandler,
  ReactFlow,
  type ReactFlowInstance,
  type Viewport
} from '@xyflow/react'

import { workflowPaletteStyle } from '@/theme'
import type { ProjectOverview, ProjectOverviewTask, ProjectWorkflowStatus } from '@/types/project'

import { createWorkflowEdges, edgeTypes, inspectWorkflowEdges } from './edges'
import {
  createWorkflowNodes,
  getWorkflowGroupCenter,
  getWorkflowStageCenter,
  nodeTypes,
  type WorkflowNodeType
} from './nodes'
import { getExecutingWorkflowStages } from './stageData'
import { getWorkflowInitialViewport, workflowFocusDuration } from './viewport'
import { WorkflowCanvasControls } from './WorkflowCanvasControls'
import { WorkflowInspectionContext } from './WorkflowInspectionContext'

import '@xyflow/react/dist/style.css'
import styles from './index.module.scss'

interface WorkflowProps {
  workflowStatus?: ProjectWorkflowStatus
  sourceWorkspace?: Pick<NonNullable<ProjectOverview['sourceWorkspace']>, 'hasPendingBaseline' | 'canConfirmBaseline'>
  recentTasks?: ProjectOverviewTask[]
  onStageClick?: (stageId: string) => void
  onOpenSourceWorkspace?: () => void
  focusedStageId?: string
  onStagePositioned?: (node: HTMLElement) => void
  focusRequest?: number
  focusEnabled?: boolean
  selectedStageId?: string
}

const proOptions = { hideAttribution: true }

interface VerificationOrigin {
  viewport: Viewport
  trigger: HTMLButtonElement
  keyboard: boolean
}

function Workflow({
  workflowStatus,
  sourceWorkspace,
  recentTasks,
  onStageClick,
  onOpenSourceWorkspace,
  focusedStageId,
  onStagePositioned,
  focusRequest,
  focusEnabled = true,
  selectedStageId
}: WorkflowProps) {
  const reactFlowRef = useRef<ReactFlowInstance<WorkflowNodeType> | null>(null)
  const flowSurfaceRef = useRef<HTMLDivElement>(null)
  const initialViewportApplied = useRef(false)
  const appliedFocusRequest = useRef<number | undefined>(undefined)
  const [hoveredNodeId, setHoveredNodeId] = useState<string>()
  const [keyboardFocusedNodeId, setKeyboardFocusedNodeId] = useState<string>()
  const [environmentFocused, setEnvironmentFocused] = useState(false)
  const [verificationOrigin, setVerificationOrigin] = useState<VerificationOrigin>()
  const returnButtonRef = useRef<HTMLButtonElement>(null)
  const nodes = useMemo(() => {
    const executingStages = getExecutingWorkflowStages(recentTasks)
    return createWorkflowNodes(workflowStatus).map((node) => {
      if (node.type !== 'pipeline-stage') return node
      return executingStages.has(node.id)
        ? { ...node, data: { ...node.data, executing: true } }
        : node
    })
  }, [recentTasks, workflowStatus])
  const edges = useMemo(() => createWorkflowEdges(workflowStatus, sourceWorkspace), [workflowStatus, sourceWorkspace])
  const currentStageId = workflowStatus?.currentStageId
  const currentStageCenter =
    getWorkflowStageCenter(currentStageId === 'ai-migration' ? 'manual' : currentStageId) ??
    getWorkflowGroupCenter(
      currentStageId === 'optimize' ? 'optimization-test' : workflowStatus?.focusGroupId
    )

  const updateViewport = useCallback(
    (instance: ReactFlowInstance<WorkflowNodeType>) => {
      if (!focusEnabled) return
      const requestedCenter =
        focusRequest === undefined
          ? null
          : (getWorkflowStageCenter(focusedStageId) ??
            getWorkflowGroupCenter(
              focusedStageId === 'optimize' ? 'optimization-test' : workflowStatus?.focusGroupId
            ))
      const notifyPositioned = () => {
        if (!onStagePositioned || !focusedStageId || appliedFocusRequest.current !== focusRequest)
          return
        const node = flowSurfaceRef.current?.querySelector<HTMLElement>(
          `.react-flow__node[data-id="${CSS.escape(focusedStageId)}"]`
        )
        if (node) onStagePositioned(node)
      }
      if (!initialViewportApplied.current) {
        const width = flowSurfaceRef.current?.clientWidth ?? 0
        const height = flowSurfaceRef.current?.clientHeight ?? 0
        if (width === 0 || height === 0) return
        const focus =
          requestedCenter ??
          getWorkflowStageCenter(selectedStageId ?? workflowStatus?.currentStageId)
        initialViewportApplied.current = true
        if (requestedCenter) appliedFocusRequest.current = focusRequest
        void instance
          .setViewport(getWorkflowInitialViewport(width, height, focus))
          .then(notifyPositioned)
      } else if (requestedCenter && appliedFocusRequest.current !== focusRequest) {
        appliedFocusRequest.current = focusRequest
        void instance
          .setCenter(requestedCenter.x, requestedCenter.y, {
            zoom: instance.getViewport().zoom,
            duration: workflowFocusDuration()
          })
          .then(notifyPositioned)
      }
    },
    [
      focusEnabled,
      onStagePositioned,
      focusRequest,
      focusedStageId,
      selectedStageId,
      workflowStatus?.currentStageId,
      workflowStatus?.focusGroupId
    ]
  )

  const handleInit = useCallback(
    (instance: ReactFlowInstance<WorkflowNodeType>) => {
      reactFlowRef.current = instance
      updateViewport(instance)
    },
    [updateViewport]
  )

  useEffect(() => {
    if (reactFlowRef.current) updateViewport(reactFlowRef.current)
  }, [updateViewport])

  const locateEnvironment = useCallback((trigger: HTMLButtonElement, keyboard: boolean) => {
    const center = getWorkflowStageCenter('env')
    const instance = reactFlowRef.current
    if (!center || !instance) return
    const viewport = instance.getViewport()
    setVerificationOrigin((previous) => previous ?? { viewport, trigger, keyboard })
    setEnvironmentFocused(true)
    void instance.setCenter(center.x, center.y, {
      zoom: viewport.zoom,
      duration: workflowFocusDuration()
    })
  }, [])

  useEffect(() => {
    if (verificationOrigin?.keyboard) returnButtonRef.current?.focus({ preventScroll: true })
  }, [verificationOrigin])

  const returnToVerification = useCallback<MouseEventHandler<HTMLButtonElement>>(
    ({ detail }) => {
      if (!verificationOrigin) return
      if (detail === 0 && verificationOrigin.trigger.isConnected) {
        verificationOrigin.trigger.focus({ preventScroll: true })
      }
      void reactFlowRef.current?.setViewport(verificationOrigin.viewport, {
        duration: workflowFocusDuration()
      })
      setVerificationOrigin(undefined)
      setEnvironmentFocused(false)
    },
    [verificationOrigin]
  )

  const clearVerificationFocus = () => {
    setVerificationOrigin(undefined)
    setEnvironmentFocused(false)
  }

  const inspectedNodeId = keyboardFocusedNodeId ?? hoveredNodeId
  const animateInspection = keyboardFocusedNodeId === undefined
  const { edges: visibleEdges, adjacentNodeIds } = useMemo(
    () => inspectWorkflowEdges(edges, inspectedNodeId, animateInspection),
    [edges, inspectedNodeId, animateInspection]
  )

  const visibleNodes = useMemo(
    () =>
      nodes.map((node): WorkflowNodeType => {
        if (node.type === 'workflow-group' && node.id === 'group-optimization-test') {
          return {
            ...node,
            data: {
              ...node.data,
              relationshipFocused: environmentFocused,
              onLocateEnvironment: locateEnvironment
            }
          }
        }
        if (node.type !== 'pipeline-stage') return node
        const selected = node.id === selectedStageId
        const relationshipFocused = environmentFocused && node.id === 'env'
        if (node.id === 'assets' && sourceWorkspace?.hasPendingBaseline === true) {
          return {
            ...node,
            data: {
              ...node.data,
              selected,
              recommended: false,
              baselinePending: true,
              hint: '源码已更新',
              hintDescription: sourceWorkspace.canConfirmBaseline
                ? '打开源码管理，将最新提交确认为分析基线。'
                : '当前暂时无法确认分析基线，可打开源码管理查看版本。',
              actionLabel: sourceWorkspace.canConfirmBaseline ? '去确认基线' : '查看版本',
              primaryAction: sourceWorkspace.canConfirmBaseline,
              onOpen: onOpenSourceWorkspace
            }
          }
        }
        if (sourceWorkspace?.hasPendingBaseline && (node.id === 'kb' || node.id === 'report')) {
          return {
            ...node,
            data: {
              ...node.data,
              selected,
              baselinePending: true,
              recommended: false,
              hint: '等待基线确认',
              hintDescription: node.id === 'kb'
                ? '在源码管理确认基线后，可发起新的扫描。'
                : '请先到源码管理确认基线。',
              actionLabel: undefined
            }
          }
        }
        if (!selected && !relationshipFocused && !node.data.actionLabel) return node

        return {
          ...node,
          data: {
            ...node.data,
            selected,
            relationshipFocused,
            onOpen: onStageClick
          }
        }
      }),
    [nodes, environmentFocused, locateEnvironment, onStageClick, selectedStageId, sourceWorkspace, onOpenSourceWorkspace]
  )

  const handleNodeClick = useCallback<NodeMouseHandler>(
    (_, node) => {
      if (node.type === 'pipeline-stage') onStageClick?.(node.id)
    },
    [onStageClick]
  )
  const handleStageKeyDown = useCallback<KeyboardEventHandler<HTMLDivElement>>(
    (event) => {
      if (!onStageClick || event.key !== 'Enter' || event.repeat || event.nativeEvent.isComposing)
        return
      const target = event.target
      if (!(target instanceof HTMLElement)) return
      // 节点内的操作是原生按钮，只有节点外壳上的 Enter 由画布处理。
      const node = nodes.find(
        (item) => item.id === target.dataset.id && item.type === 'pipeline-stage'
      )
      if (!node) return
      event.preventDefault()
      event.stopPropagation()
      onStageClick(node.id)
    },
    [nodes, onStageClick]
  )
  const handleNodeMouseEnter = useCallback<NodeMouseHandler>((_, node) => {
    if (node.type === 'pipeline-stage') setHoveredNodeId(node.id)
  }, [])
  const handleNodeMouseLeave = useCallback<NodeMouseHandler>(() => setHoveredNodeId(undefined), [])
  const clearRelationshipFocus = useCallback(() => setEnvironmentFocused(false), [])
  const handleStageFocus = useCallback<FocusEventHandler<HTMLDivElement>>(({ target }) => {
    const node =
      target instanceof HTMLElement && target.matches(':focus-visible')
        ? target.closest<HTMLElement>('.react-flow__node-pipeline-stage')
        : null
    setKeyboardFocusedNodeId(node?.dataset.id)
  }, [])
  const handleStageBlur = useCallback(() => setKeyboardFocusedNodeId(undefined), [])

  return (
    <div
      className={styles.canvasPanel}
      data-inspecting={inspectedNodeId ? true : undefined}
      style={workflowPaletteStyle}
    >
      <div
        className={styles.flowSurface}
        ref={flowSurfaceRef}
        onFocusCapture={handleStageFocus}
        onBlurCapture={handleStageBlur}
      >
        <WorkflowInspectionContext value={adjacentNodeIds}>
          <ReactFlow
            nodes={visibleNodes}
            nodeTypes={nodeTypes}
            edges={visibleEdges}
            edgeTypes={edgeTypes}
            edgesFocusable={false}
            nodesDraggable={false}
            nodesConnectable={false}
            minZoom={0.25}
            onNodeClick={handleNodeClick}
            onKeyDownCapture={handleStageKeyDown}
            onNodeMouseEnter={handleNodeMouseEnter}
            onNodeMouseLeave={handleNodeMouseLeave}
            onPaneClick={clearRelationshipFocus}
            onInit={handleInit}
            proOptions={proOptions}
          >
            <Background gap={20} size={1} color="#c5d1e2" />
            <Background
              id="workflow-grid"
              gap={120}
              size={6}
              color="#c3cfe0"
              variant={BackgroundVariant.Cross}
            />
            <WorkflowCanvasControls
              currentStageCenter={focusEnabled ? currentStageCenter : null}
              onFocusCurrentStage={clearVerificationFocus}
              onReturnToVerification={verificationOrigin ? returnToVerification : undefined}
              returnButtonRef={returnButtonRef}
            />
          </ReactFlow>
        </WorkflowInspectionContext>
      </div>
    </div>
  )
}

export default Workflow
