import { useEffect, useEffectEvent, useId, useRef, useState } from 'react'
import {
  CaretRightFilled,
  CheckOutlined,
  CloseOutlined,
  PauseOutlined,
  StepBackwardOutlined,
  StepForwardOutlined
} from '@ant-design/icons'
import { Button, Tour, type TourProps } from 'antd'

import { demoPauseMs, tourAutoplayEnabled, tourSteps } from './model'

import styles from './index.module.scss'

export interface PlaybackState {
  paused: boolean
  setPaused: (value: boolean) => void
}

interface SpotlightProps {
  index: number
  target: Exclude<NonNullable<TourProps['steps']>[number]['target'], undefined>
  description: string
  placement?: NonNullable<TourProps['steps']>[number]['placement']
  heading?: string
  playback: PlaybackState & {
    next?: string
    advance?: () => void
    previous?: () => void
  }
  onBack?: () => void
  onNext: () => void
  onClose: () => void
}

function PlaybackCue({ playback, index }: Pick<SpotlightProps, 'playback' | 'index'>) {
  const { next, paused, setPaused, previous } = playback
  const advance = useEffectEvent(() => playback.advance?.())
  const remaining = useRef(demoPauseMs)
  const [seconds, setSeconds] = useState(Math.ceil(demoPauseMs / 1000))
  useEffect(() => {
    if (!tourAutoplayEnabled || !next || paused) return
    const deadline = performance.now() + remaining.current
    let timer: number
    const tick = () => {
      const left = deadline - performance.now()
      if (left <= 0) {
        advance()
        return
      }
      const wholeSeconds = Math.ceil(left / 1000)
      setSeconds(wholeSeconds)
      timer = window.setTimeout(tick, Math.ceil(left - (wholeSeconds - 1) * 1000))
    }
    tick()
    return () => {
      window.clearTimeout(timer)
      remaining.current = Math.max(0, deadline - performance.now())
    }
  }, [next, paused])

  const rewind = () => {
    setPaused(true)
    previous?.()
  }
  const cueLabel = !tourAutoplayEnabled
    ? '下一帧'
    : paused
      ? `已暂停 · 剩余 ${seconds} 秒`
      : `自动演示 · ${seconds} 秒后展示`
  const nextStage = tourSteps[index + 1]
  return (
    <div className={styles.playbackCue} data-playing={Boolean(next)}>
      {tourAutoplayEnabled && next ? (
        <button
          className={styles.playbackSymbol}
          type="button"
          aria-label={paused ? '继续播放' : '暂停播放'}
          title={paused ? '继续播放' : '暂停播放'}
          onClick={() => setPaused(!paused)}
        >
          <span
            className={styles.progressRing}
            style={{
              animationDuration: `${demoPauseMs}ms`,
              animationPlayState: paused ? 'paused' : 'running'
            }}
          />
          {paused ? <CaretRightFilled /> : <PauseOutlined />}
        </button>
      ) : next ? null : (
        <span className={styles.playbackSymbol} aria-hidden>
          <CheckOutlined />
        </span>
      )}
      <div className={styles.playbackCopy}>
        <small>
          {next ? cueLabel : '本阶段演示完毕'}
        </small>
        <strong aria-live="polite">
          {next ??
            (nextStage ? `点「进入${nextStage.title}」继续` : '看完改动后，点「完成引导」')}
        </strong>
      </div>
      <div className={styles.frameButtons} role="group" aria-label="逐帧播放">
        <Button
          size="small"
          type="text"
          icon={<StepBackwardOutlined />}
          aria-label="上一帧"
          title="上一帧"
          disabled={!previous}
          onClick={rewind}
        />
        <Button
          size="small"
          type="text"
          icon={<StepForwardOutlined />}
          aria-label="下一帧"
          title="下一帧"
          disabled={!playback.advance}
          onClick={playback.advance}
        />
      </div>
    </div>
  )
}

type SpotlightActionsProps = Pick<
  SpotlightProps,
  'target' | 'index' | 'onBack' | 'onNext' | 'onClose'
> & { descriptionId: string }

function SpotlightActions({
  target,
  index,
  onBack,
  onNext,
  onClose,
  descriptionId
}: SpotlightActionsProps) {
  const actionsRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    let frame = 0
    const focusDeadline = performance.now() + 1000
    // Tour 的浮层通过门户定位，挂载后的首帧可能还不可见。
    const focusFirst = () => {
      const first = actionsRef.current?.querySelector('button')
      first?.focus({ preventScroll: true })
      if (document.activeElement !== first && performance.now() < focusDeadline) {
        frame = requestAnimationFrame(focusFirst)
      }
    }
    frame = requestAnimationFrame(focusFirst)

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        event.stopPropagation()
        onClose()
        return
      }
      if (event.key !== 'Tab') return
      const actions = actionsRef.current
      if (!actions) return
      const [close, ...navigation] = Array.from(
        actions.querySelectorAll<HTMLButtonElement>('button')
      )
      if (!close) return
      const controls =
        actions
          .closest('.ant-tour')
          ?.querySelectorAll<HTMLButtonElement>('[data-playing] button:not(:disabled)') ?? []
      const anchor = index > 0 ? (typeof target === 'function' ? target() : target) : null
      const links =
        anchor?.querySelectorAll<HTMLElement>('button:not(:disabled), a[href], summary') ?? []
      const order = [
        close,
        ...Array.from(controls),
        ...navigation,
        ...(anchor ? [anchor, ...Array.from(links)] : [])
      ]
      const position = order.indexOf(document.activeElement as HTMLElement)
      const offset = event.shiftKey ? -1 : 1
      event.preventDefault()
      event.stopPropagation()
      order[(position + offset + order.length) % order.length]?.focus()
    }
    document.addEventListener('keydown', handleKeyDown, true)
    return () => {
      cancelAnimationFrame(frame)
      document.removeEventListener('keydown', handleKeyDown, true)
    }
  }, [index, target, onClose])

  const next = tourSteps[index + 1]

  return (
    <div
      className={styles.spotlightActions}
      role="group"
      aria-label={`${tourSteps[index]!.title}导览`}
      aria-describedby={descriptionId}
      ref={actionsRef}
    >
      <Button
        type="text"
        className={styles.spotlightClose}
        icon={<CloseOutlined />}
        aria-label="退出引导"
        title="退出引导"
        onClick={onClose}
      />
      {onBack ? (
        <Button size="small" type="text" onClick={onBack}>
          上一步
        </Button>
      ) : null}
      <Button size="small" type="primary" onClick={onNext}>
        {next ? `进入${next.title}` : '完成引导'}
      </Button>
    </div>
  )
}

export default function OnboardingSpotlight({
  target,
  description,
  heading,
  placement,
  playback,
  ...actions
}: SpotlightProps) {
  const descriptionId = useId()
  const { index, onClose } = actions

  return (
    <Tour
      open
      current={index}
      keyboard={false}
      closable={false}
      scrollIntoViewOptions={false}
      zIndex={1100}
      gap={{ offset: [7, 7], radius: 12 }}
      mask={{ color: 'rgba(15, 29, 54, 0.56)' }}
      classNames={{ root: styles.spotlight }}
      styles={{
        section: { borderRadius: 14 },
        title: { fontSize: 16 },
        footer: { alignItems: 'center' }
      }}
      onClose={onClose}
      steps={tourSteps.map(({ title }, position) => ({
        title,
        ...(position === index && {
          title: (
            <div className={styles.stageHeading}>
              <small>
                {title} · {index + 1} / {tourSteps.length}
              </small>
              <span>{heading ?? title}</span>
            </div>
          ),
          target,
          placement: placement ?? (index === 0 ? 'bottomRight' : 'left'),
          style: { width: 'min(380px, calc(100vw - 24px))', maxWidth: 'none' },
          description: (
            <>
              <span aria-live="polite" id={descriptionId}>
                {description}
              </span>
              <PlaybackCue index={index} playback={playback} />
            </>
          )
        })
      }))}
      actionsRender={() => (
        <SpotlightActions target={target} {...actions} descriptionId={descriptionId} />
      )}
    />
  )
}
