import { Alert, Button } from 'antd'

import { accessStatus, type useMigrationArtifact } from '../useMigrationRun'

export default function ArtifactStatus({
  label,
  artifact,
  refreshRun
}: {
  label: string
  artifact: ReturnType<typeof useMigrationArtifact>
  refreshRun: () => void
}) {
  if (!artifact.available || artifact.isError) {
    const status = accessStatus(artifact.error)
    const description =
      status === 403
        ? `没有权限读取${label}`
        : status === 404 || !artifact.available
          ? `暂未找到${label}`
          : `${label}读取失败`
    return (
      <Alert
        title={description}
        type="warning"
        action={
          status === 403 ? undefined : (
            <Button
              size="small"
              onClick={artifact.available ? () => void artifact.refetch() : refreshRun}
            >
              重试
            </Button>
          )
        }
      />
    )
  }
  if (artifact.isPending) return <p role="status">正在读取{label}…</p>
  if (artifact.data?.truncated)
    return <Alert title={`${label}预览已截断，可在概览下载完整文件。`} type="info" />
  return null
}
