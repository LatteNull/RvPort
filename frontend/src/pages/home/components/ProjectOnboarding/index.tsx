import { useEffect, useState } from 'react'
import { CheckOutlined } from '@ant-design/icons'
import { Button } from 'antd'

import BaseModal from '@/components/BaseModal'

import CreateProjectPreview from './CreateProjectPreview'
import { type TourScreen, tourSteps } from './model'
import OnboardingSpotlight from './OnboardingSpotlight'
import StagePreview from './StagePreview'

import styles from './index.module.scss'

interface ProjectOnboardingProps {
  screen: TourScreen
  onWelcomeShown: () => void
  emptyAccount: boolean
  createTarget: () => HTMLElement
  onChange: (screen: TourScreen) => void
  onClose: () => void
  onCreate: () => void
}

export default function ProjectOnboarding({
  screen,
  onWelcomeShown,
  emptyAccount,
  createTarget,
  onChange,
  onClose,
  onCreate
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
  if (screen === 'complete') {
    return (
      <BaseModal
        visible
        width={440}
        maskClosable={false}
        onCancel={onClose}
        footer={null}
        styles={{
          container: {
            padding: 0,
            maxHeight: 'calc(100vh - 48px)',
            overflowY: 'auto',
            borderRadius: 20
          },
          header: { margin: 0, padding: 0, border: 0, background: 'transparent' },
          body: { padding: 0 }
        }}
        title={
          <div className={styles.finishHeading}>
            <span className={styles.finishMark} aria-hidden>
              <CheckOutlined />
            </span>
            <span>已完成新手引导</span>
          </div>
        }
      >
        <div className={styles.finishBody}>
          <p>
            {emptyAccount
              ? '新建项目，导入自己的源码，就可以开始第一次扫描。'
              : '回到项目列表，打开工作台，继续自己的迁移。'}
          </p>
          <div className={styles.finishActions}>
            {emptyAccount && (
              <Button type="primary" onClick={onCreate}>
                新建项目
              </Button>
            )}
            <Button type={emptyAccount ? 'text' : 'primary'} onClick={onClose}>
              返回项目列表
            </Button>
          </div>
        </div>
      </BaseModal>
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

  if (screen === 'welcome') {
    return (
      <BaseModal
        visible
        width={860}
        title="把你的软件从 x86 迁移到 RISC-V"
        maskClosable={false}
        onCancel={onClose}
        footer={
          <div className={styles.modalFooter}>
            <small className={styles.reminder}>此引导每七天显示一次。</small>
            <div className={styles.actions}>
              <Button onClick={onClose}>进入项目列表</Button>
              <Button type="primary" onClick={() => onChange('create')}>
                开始导览
              </Button>
            </div>
          </div>
        }
      >
        <p className={styles.welcomeLead}>
          RvPort 帮你找出源码迁到 RISC-V
          时需要修改的地方，并审阅修复方案。五个阶段会分别演示操作和结果，点「下一步」切换阶段。
        </p>
        <ol className={styles.roadmap} aria-label="迁移流程">
          {tourSteps.map(({ id, title, summary }, index) => (
            <li key={id}>
              <span className={styles.order} aria-hidden="true">
                {index + 1}
              </span>
              <strong>{title}</strong>
              <p>{summary}</p>
            </li>
          ))}
        </ol>
      </BaseModal>
    )
  }

  return <StagePreview playback={playback} stage={screen} onChange={startStage} onClose={onClose} />
}
