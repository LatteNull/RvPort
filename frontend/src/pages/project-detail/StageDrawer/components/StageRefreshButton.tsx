import { ReloadOutlined } from '@ant-design/icons'
import { Button, Tooltip } from 'antd'

export interface StageRefreshAction {
  label: string
  onClick: () => void
  loading?: boolean
}

export default function StageRefreshButton({ label, onClick, loading }: StageRefreshAction) {
  return (
    <Tooltip title={label}>
      <Button
        aria-label={label}
        type="text"
        icon={<ReloadOutlined aria-hidden />}
        loading={loading}
        onClick={onClick}
      />
    </Tooltip>
  )
}
