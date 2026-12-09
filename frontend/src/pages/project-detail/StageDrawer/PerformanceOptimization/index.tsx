import StageStateNotice from '../components/StageStateNotice'
import StageSurface from '../components/StageSurface'
import type { StageDrawerProps } from '../types'

export default function PerformanceOptimization({ visible, onClose }: StageDrawerProps) {
  return (
    <StageSurface title={{ title: '性能优化' }} visible={visible} onClose={onClose}>
      <StageStateNotice
        startup
        variant="unavailable"
        title="性能优化暂未接入"
        description="当前版本尚未提供独立的性能优化任务。"
      />
    </StageSurface>
  )
}
