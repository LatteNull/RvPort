import { useState } from 'react'

import CreateProjectPreview from './CreateProjectPreview'
import { setTourHidden, type TourScreen } from './model'
import OnboardingSpotlight from './OnboardingSpotlight'
import StagePreview from './StagePreview'
import TourOverview from './TourOverview'

interface ProjectOnboardingProps {
  screen: TourScreen
  userId: string
  createTarget: () => HTMLElement
  onChange: (screen: TourScreen) => void
  onClose: () => void
}

export default function ProjectOnboarding({
  screen,
  userId,
  createTarget,
  onChange,
  onClose
}: ProjectOnboardingProps) {
  const [hideOnReturn, setHideOnReturn] = useState(false)
  const [paused, setPaused] = useState(false)
  const playback = { paused, setPaused }
  const startStage = (next: TourScreen) => {
    setPaused(false)
    onChange(next)
  }
  if (screen === 'welcome' || screen === 'complete') {
    return (
      <TourOverview
        complete={screen === 'complete'}
        hideOnReturn={hideOnReturn}
        onHideChange={(hide) => {
          setHideOnReturn(hide)
          setTourHidden(userId, hide)
        }}
        onStart={() => onChange('create')}
        onClose={onClose}
      />
    )
  }

  if (screen === 'create') {
    return (
      <OnboardingSpotlight
        index={0}
        target={createTarget}
        playback={{ ...playback, next: '项目配置', advance: () => onChange('form') }}
        heading="从项目列表新建迁移项目"
        description="点击「新建」可打开项目表单，查看项目名称和迁移方向。"
        onNext={() => startStage('assets')}
        onClose={onClose}
      />
    )
  }

  if (screen === 'form') {
    return (
      <CreateProjectPreview
        playback={playback}
        onPrevious={() => onChange('create')}
        onNext={() => startStage('assets')}
        onClose={onClose}
      />
    )
  }

  return <StagePreview playback={playback} stage={screen} onChange={startStage} onClose={onClose} />
}
