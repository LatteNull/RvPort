import { lazy, type ReactNode, Suspense, useCallback, useEffect, useRef, useState } from 'react'
import { Button } from 'antd'

import {
  hasSeenProjectOnboarding,
  isWorkspaceStep,
  migrateOnboardingReminder,
  rememberProjectOnboarding,
  type TourScreen
} from './model'

import styles from './index.module.scss'

const ProjectOnboarding = lazy(() => import('./index'))

interface ProjectActionsProps {
  userId?: string
  onCreate: () => void
  renderProjects: (actions: ReactNode) => ReactNode
}

export default function ProjectActions({
  userId,
  onCreate,
  renderProjects
}: ProjectActionsProps) {
  const [screen, setScreen] = useState<TourScreen | null>(() =>
    userId && !hasSeenProjectOnboarding(userId) ? 'welcome' : null
  )
  const createAnchor = useRef<HTMLSpanElement>(null)
  const createTarget = useCallback(
    () => createAnchor.current?.querySelector('button') ?? document.body,
    []
  )
  useEffect(() => {
    if (userId) migrateOnboardingReminder(userId)
  }, [userId])

  const rememberWelcome = useCallback(() => {
    if (userId && !hasSeenProjectOnboarding(userId)) rememberProjectOnboarding(userId)
  }, [userId])
  const closeTour = useCallback(() => {
    setScreen(null)
    requestAnimationFrame(() => createAnchor.current?.querySelector('button')?.focus())
  }, [])

  const actions = (
    <div className={styles.projectActions}>
      <span ref={createAnchor}>
        <Button
          type="primary"
          className={styles.createButton}
          onClick={() => {
            if (screen === 'create') setScreen('form')
            else if (!screen) onCreate()
          }}
        >
          + 新建
        </Button>
      </span>
    </div>
  )

  return (
    <>
      <div hidden={isWorkspaceStep(screen)}>{renderProjects(actions)}</div>
      {screen && (
        <Suspense fallback={null}>
          <ProjectOnboarding
            screen={screen}
            createTarget={createTarget}
            onWelcomeShown={rememberWelcome}
            onChange={setScreen}
            onClose={closeTour}
          />
        </Suspense>
      )}
    </>
  )
}
