import { useEffect, useState } from 'react'

import CreateProjectPreview from './CreateProjectPreview'
import type { TourScreen } from './model'
import OnboardingSpotlight from './OnboardingSpotlight'
import StagePreview from './StagePreview'
import TourOverview from './TourOverview'

interface ProjectOnboardingProps {
  screen: TourScreen
  onWelcomeShown: () => void
  createTarget: () => HTMLElement
  onChange: (screen: TourScreen) => void
  onClose: () => void
}

export default function ProjectOnboarding({
  screen,
  onWelcomeShown,
  createTarget,
  onChange,
  onClose
}: ProjectOnboardingProps) {
  useEffect(() => {
    if (screen === 'welcome') onWelcomeShown()
  }, [screen, onWelcomeShown])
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
