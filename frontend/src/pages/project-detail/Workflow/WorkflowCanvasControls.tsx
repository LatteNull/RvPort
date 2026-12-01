import {
  AimOutlined,
  FullscreenOutlined,
  MinusOutlined,
  PlusOutlined,
  RollbackOutlined
} from '@ant-design/icons'
import { Panel, useReactFlow, useStore, useStoreApi, type XYPosition } from '@xyflow/react'
import type { MouseEventHandler, RefObject } from 'react'

import { getWorkflowInitialViewport, workflowFocusDuration } from './viewport'

import styles from './index.module.scss'

const fitViewOptions = { padding: 0.08, minZoom: 0.25, maxZoom: 1 }

export function WorkflowCanvasControls({
  currentStageCenter,
  onFocusCurrentStage,
  onReturnToVerification,
  returnButtonRef
}: {
  currentStageCenter: XYPosition | null
  onFocusCurrentStage: () => void
  onReturnToVerification?: MouseEventHandler<HTMLButtonElement>
  returnButtonRef: RefObject<HTMLButtonElement | null>
}) {
  const zoom = useStore((store) => Math.round(store.transform[2] * 100))
  const store = useStoreApi()
  const { zoomIn, zoomOut, fitView, setCenter } = useReactFlow()
  const focusCurrentStage = () => {
    if (!currentStageCenter) return
    const { width, height } = store.getState()
    onFocusCurrentStage()
    void setCenter(currentStageCenter.x, currentStageCenter.y, {
      zoom: getWorkflowInitialViewport(width, height).zoom,
      duration: workflowFocusDuration()
    })
  }
  return (
    <Panel
      position="bottom-left"
      className={styles.zoomControls}
      role="group"
      aria-label="画布缩放"
    >
      <button type="button" aria-label="缩小" title="缩小" onClick={() => void zoomOut()}>
        <MinusOutlined aria-hidden />
      </button>
      <span aria-label={`当前缩放 ${zoom}%`}>{zoom}%</span>
      <button type="button" aria-label="放大" title="放大" onClick={() => void zoomIn()}>
        <PlusOutlined aria-hidden />
      </button>
      <button
        type="button"
        className={styles.labeledButton}
        onClick={() => void fitView({ ...fitViewOptions, duration: workflowFocusDuration() })}
      >
        <FullscreenOutlined aria-hidden />
        查看全图
      </button>
      {currentStageCenter ? (
        <button type="button" className={styles.labeledButton} onClick={focusCurrentStage}>
          <AimOutlined aria-hidden />
          回到当前阶段
        </button>
      ) : null}
      {onReturnToVerification ? (
        <button
          className={styles.labeledButton}
          ref={returnButtonRef}
          type="button"
          onClick={onReturnToVerification}
        >
          <RollbackOutlined aria-hidden />
          返回验证与优化
        </button>
      ) : null}
    </Panel>
  )
}
