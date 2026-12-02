import { ReloadOutlined } from '@ant-design/icons'
import { Alert, Button, Tooltip } from 'antd'

import ContentState from '@/components/ContentState'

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
      canImport={drawer.canImport}
      gitForm={drawer.gitForm}
      isEditing={drawer.isEditing}
      isSaving={drawer.isUploading || drawer.isUpdatingGit}
      managed={Boolean(drawer.workspace && drawer.workspace.state !== 'UNINITIALIZED')}
      sourceModeLocked={Boolean(drawer.lockedSourceMode)}
      sourceTask={drawer.sourceTask}
      onCancel={drawer.resetSourceInput}
      onGitSubmit={drawer.handleGitUpdate}
      onSourceModeChange={drawer.setSourceMode}
      onStartUpdate={drawer.startSourceUpdate}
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
      extra={
        <Tooltip title="刷新">
          <Button
            aria-label="刷新"
            icon={<ReloadOutlined />}
            loading={drawer.isFetching}
            type="text"
            onClick={() => void drawer.refetch()}
          />
        </Tooltip>
      }
      loading={drawer.isLoading}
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
