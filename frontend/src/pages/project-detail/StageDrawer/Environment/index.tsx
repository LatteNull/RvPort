import { lazy, Suspense, useContext, useEffect, useState } from 'react'
import { Form, Modal } from 'antd'

import BaseModal from '@/components/BaseModal'
import TableViewStateProvider from '@/components/BaseTable/TableViewStateProvider'
import { WORKFLOW_DRAWER_WIDTHS } from '@/theme'

import { StagePresentationContext } from '../components/StagePresentationContext'
import StageStartNotice from '../components/StageStartNotice'
import StageSurface from '../components/StageSurface'
import StageViewLoading from '../components/StageViewLoading'
import type { StageDrawerProps } from '../types'
import { EnvironmentDrawerFooter, EnvironmentDrawerTitle } from './components/drawer-chrome'
import List from './components/List'
import SelectionSummary from './components/SelectionSummary'
import { useEnvironmentDrawer } from './useEnvironmentDrawer'

import styles from './index.module.scss'

const loadFormView = () => import('./components/Form')
const loadScriptForm = () => import('./components/ScriptForm')

const Executions = lazy(() => import('./components/Executions'))
const FormView = lazy(loadFormView)
const ScriptForm = lazy(loadScriptForm)
const LogView = lazy(() =>
  import('./components/views').then((module) => ({ default: module.LogView }))
)

export default function Env({
  projectId,
  visible,
  stage,
  onClose,
  onDirtyChange
}: StageDrawerProps) {
  const isPanel = useContext(StagePresentationContext) === 'panel'
  const drawer = useEnvironmentDrawer(projectId, visible, onClose)
  const [modal, modalContextHolder] = Modal.useModal()
  const isFormView = drawer.view.type === 'create' || drawer.view.type === 'edit'
  const interactiveView = isFormView ? 'form' : drawer.view.type === 'script' ? 'script' : null
  const isExecutionView = drawer.view.type === 'history' || drawer.view.type === 'log'
  const [loadedInteractiveView, setLoadedInteractiveView] = useState<'form' | 'script' | null>(null)

  useEffect(() => {
    onDirtyChange?.(drawer.hasUnsavedChanges)
    return () => onDirtyChange?.(false)
  }, [drawer.hasUnsavedChanges, onDirtyChange])

  useEffect(() => {
    if (!interactiveView) return
    let active = true
    const loadView = interactiveView === 'form' ? loadFormView : loadScriptForm
    void loadView().then(
      () => {
        if (active) setLoadedInteractiveView(interactiveView)
      },
      () => undefined // The lazy component reports load failures to the route boundary.
    )
    return () => {
      active = false
    }
  }, [interactiveView])

  const hasFooter = interactiveView !== null && loadedInteractiveView === interactiveView
  const requestInteractiveClose = () => {
    if (drawer.isBusy()) return
    if (!drawer.hasUnsavedChanges) {
      drawer.showList()
      return
    }

    modal.confirm({
      cancelText: '继续编辑',
      content: '当前填写的内容尚未保存，关闭后将无法恢复。',
      okButtonProps: { danger: true },
      okText: '放弃更改',
      title: '放弃未保存的更改？',
      onOk: drawer.showList
    })
  }

  const listContent = drawer.inventoryEmpty ? (
    <StageStartNotice
      ready
      title="可以开始配置运行环境"
      description="新建 x86 源环境或 RISC-V 目标环境，供后续构建、验证和测试使用。"
      primaryAction={{ label: '新建环境', onClick: drawer.showCreate }}
    />
  ) : drawer.isListReady && !drawer.checkingInventory ? (
    <div className={styles.listView}>
      {drawer.runtimeEnvironments ? (
        <SelectionSummary environments={drawer.runtimeEnvironments} />
      ) : null}
      <List
        showRefresh={isPanel}
        actions={{
          checkingEnvironmentId: drawer.checkingEnvironmentId,
          onCheck: drawer.handleCheck,
          onCreate: drawer.showCreate,
          onEdit: drawer.showEdit,
          onHistory: drawer.showHistory,
          onRefresh: drawer.handleRefresh,
          onRunScript: drawer.showRunScript,
          onSetCurrent: drawer.handleSetRuntimeEnvironment,
          settingRuntimeEnvironmentId: drawer.settingRuntimeEnvironmentId
        }}
        projectId={projectId ?? ''}
        runtimeEnvironments={drawer.runtimeEnvironments}
      />
    </div>
  ) : null

  const footer = hasFooter ? (
    <EnvironmentDrawerFooter
      isRunningScript={drawer.isRunningScript}
      isSaving={drawer.isSaving}
      isTestingConnection={drawer.isTestingConnection}
      onRunScript={drawer.handleRunScript}
      onSave={drawer.handleSave}
      onShowList={requestInteractiveClose}
      view={drawer.view}
    />
  ) : null
  const title = (
    <EnvironmentDrawerTitle
      stage={stage}
      view={drawer.view}
      showBack={!isPanel && drawer.view.type !== 'list'}
      busy={drawer.busy}
      onRefresh={isPanel ? drawer.handleRefresh : undefined}
      onBack={() => {
        if (drawer.view.type === 'log') drawer.showHistory(drawer.view.environment)
        else requestInteractiveClose()
      }}
    />
  )
  const detailContent = isExecutionView ? (
    <Suspense fallback={<StageViewLoading description="正在加载执行记录" variant="table" />}>
      {drawer.view.type === 'history' ? (
        <Executions
          environment={drawer.view.environment}
          projectId={projectId ?? ''}
          onViewLog={drawer.showLog}
        />
      ) : null}
      {drawer.view.type === 'log' ? (
        <LogView
          loading={drawer.isExecutionDetailLoading}
          error={drawer.isExecutionDetailError}
          onRetry={() => void drawer.refetchExecutionDetail()}
          execution={drawer.executionDetail}
          onTaskCompleted={() => void drawer.refetchExecutionDetail()}
        />
      ) : null}
    </Suspense>
  ) : (
    <Suspense
      fallback={
        <StageViewLoading
          description={isFormView ? '正在加载环境表单' : '正在加载脚本表单'}
          variant="form"
        />
      }
    >
      {isFormView ? (
        <Form
          className={styles.environmentForm}
          disabled={drawer.busy}
          form={drawer.form}
          layout="vertical"
          onValuesChange={drawer.handleEnvironmentFormValuesChange}
        >
          <FormView
            key={drawer.view.type === 'edit' ? drawer.view.environment.id : 'create'}
            busy={drawer.busy}
            isBusy={drawer.isBusy}
            environment={drawer.view.type === 'edit' ? drawer.view.environment : undefined}
            isTestingConnection={drawer.isTestingConnection}
            jumpHostOptions={drawer.jumpHostOptions}
            mode={drawer.view.type === 'create' ? 'create' : 'edit'}
            onTestConnection={() => void drawer.handleTestConnection()}
            onValuesChange={drawer.handleEnvironmentFormValuesChange}
          />
        </Form>
      ) : null}
      {drawer.view.type === 'script' ? (
        <Form
          className={styles.scriptForm}
          disabled={drawer.busy}
          form={drawer.scriptForm}
          layout="vertical"
          onValuesChange={drawer.handleScriptFormValuesChange}
        >
          <ScriptForm busy={drawer.busy} environment={drawer.view.environment} />
        </Form>
      ) : null}
    </Suspense>
  )

  return (
    <TableViewStateProvider key={projectId} active={visible}>
      {modalContextHolder}
      <StageSurface
        refresh={
          !isPanel && (drawer.view.type === 'list' || isExecutionView)
            ? {
                label:
                  drawer.view.type === 'history'
                    ? '刷新执行记录'
                    : drawer.view.type === 'log'
                      ? '刷新执行日志'
                      : '刷新环境列表',
                onClick: () => void drawer.handleRefresh()
              }
            : undefined
        }
        size={
          drawer.view.type !== 'list' ||
          !drawer.isListReady ||
          drawer.checkingInventory ||
          drawer.inventoryEmpty
            ? WORKFLOW_DRAWER_WIDTHS.standard
            : WORKFLOW_DRAWER_WIDTHS.wide
        }
        formColumn={interactiveView !== null}
        listStateScope="external"
        afterOpenChange={drawer.handleAfterOpenChange}
        keyboard={!drawer.busy}
        closable={!drawer.busy}
        maskClosable={!drawer.busy}
        loading={!drawer.isListReady || drawer.checkingInventory}
        title={isPanel ? (stage?.title ?? '环境管理') : title}
        footer={isPanel ? null : footer}
        visible={visible}
        onClose={drawer.handleClose}
      >
        {isPanel || drawer.view.type === 'list' ? listContent : detailContent}
      </StageSurface>
      {isPanel ? (
        <BaseModal
          busy={drawer.busy}
          destroyOnHidden
          footer={footer}
          maskClosable={false}
          title={title}
          visible={visible && drawer.view.type !== 'list'}
          width={isExecutionView ? 960 : 760}
          onCancel={requestInteractiveClose}
        >
          {detailContent}
        </BaseModal>
      ) : null}
    </TableViewStateProvider>
  )
}
