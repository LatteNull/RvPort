import { PlusOutlined } from '@ant-design/icons'
import { Alert, Button } from 'antd'

import ContentState from '@/components/ContentState'
import { WORKFLOW_DRAWER_WIDTHS } from '@/theme'

import StageSurface from '../components/StageSurface'
import type { StageDrawerProps } from '../types'
import { AssetsOverview } from './components/content'
import { AssetsTitle } from './components/drawer-chrome'
import { SourceWorkspacePanel } from './components/SourceWorkspacePanel'
import { useAssetsDrawer } from './useAssetsDrawer'

import styles from './index.module.scss'

export default function Assets({
  projectId,
  visible,
  stage,
  onClose,
  onDirtyChange
}: StageDrawerProps) {
  const drawer = useAssetsDrawer(projectId, visible, onDirtyChange)
  const content = (
    <AssetsOverview
      artifact={drawer.artifact}
      gitForm={drawer.gitForm}
      gitSyncInput={drawer.gitSyncInput}
      isEditing={drawer.isEditing}
      isSaving={drawer.isUploading || drawer.isUpdatingGit}
      managed={Boolean(drawer.workspace && drawer.workspace.state !== 'UNINITIALIZED')}
      sourceModeLocked={Boolean(drawer.lockedSourceMode)}
      sourceTask={drawer.sourceTask}
      onCancel={drawer.resetSourceInput}
      onGitSubmit={drawer.handleGitUpdate}
      onSourceModeChange={drawer.setSourceMode}
      onUploadSubmit={drawer.handleUpload}
      sourceMode={drawer.view}
      uploadForm={drawer.uploadForm}
    />
  )

  return (
    <StageSurface
      afterOpenChange={(open) => {
        if (!open) drawer.resetSourceInput()
      }}
      refresh={{ label: '刷新', loading: drawer.isFetching, onClick: () => void drawer.refetch() }}
      size={
        drawer.isEditing || (drawer.workspace?.state === 'UNINITIALIZED' && !drawer.artifact)
          ? WORKFLOW_DRAWER_WIDTHS.standard
          : drawer.workspace
            ? WORKFLOW_DRAWER_WIDTHS.wide
            : undefined
      }
      loading={drawer.isLoading}
      styles={{ body: { display: 'flex', flexDirection: 'column' } }}
      title={<AssetsTitle stage={stage} />}
      visible={visible}
      onClose={onClose}
    >
      {drawer.isError ? (
        <div className={styles.statePanel}>
          <ContentState kind="error" description="源码制品详情加载失败">
            <Button type="primary" onClick={() => void drawer.refetch()}>
              重试
            </Button>
          </ContentState>
        </div>
      ) : null}
      {!drawer.isLoading && !drawer.isError ? (
        drawer.workspace && projectId ? (
          <SourceWorkspacePanel
            key={projectId}
            projectId={projectId}
            editingSource={drawer.isEditing}
            importAction={
              drawer.canImport && !drawer.isEditing ? (
                <Button
                  disabled={drawer.isImportPending || drawer.isUpdatingGit || drawer.isUploading}
                  icon={<PlusOutlined aria-hidden />}
                  type="text"
                  onClick={drawer.startSourceUpdate}
                >
                  新增源码版本
                </Button>
              ) : undefined
            }
            revisionId={drawer.artifact?.id}
            workspace={drawer.workspace}
            visible={visible}
          >
            {content}
          </SourceWorkspacePanel>
        ) : (
          <div className={styles.overview}>
            <Alert
              type="info"
              title="源码工作区暂不可用"
              description="当前服务未返回工作区状态，暂无法管理提交或确认基线。"
            />
            {drawer.artifact ? content : null}
          </div>
        )
      ) : null}
    </StageSurface>
  )
}
