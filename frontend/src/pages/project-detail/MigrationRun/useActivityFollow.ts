import { type RefObject, useLayoutEffect, useRef, useState } from 'react'

const bottomTolerance = 8

function isAtBottom(viewport: HTMLElement) {
  return viewport.scrollHeight - viewport.clientHeight - viewport.scrollTop <= bottomTolerance
}

export function useActivityFollow(
  activityRef: RefObject<HTMLElement | null>,
  revision: string,
  reviewing: boolean
) {
  const follow = useRef(true)
  const lastRevision = useRef(revision)
  const [position, setPosition] = useState<'latest' | 'earlier' | 'unread'>('latest')

  useLayoutEffect(() => {
    const viewport = activityRef.current
    if (!viewport) return

    const syncPosition = () => {
      const atBottom = isAtBottom(viewport)
      follow.current = atBottom
      setPosition((previous) =>
        atBottom ? 'latest' : previous === 'unread' ? previous : 'earlier'
      )
    }
    viewport.addEventListener('scroll', syncPosition, { passive: true })
    return () => viewport.removeEventListener('scroll', syncPosition)
  }, [activityRef])

  useLayoutEffect(() => {
    const frame = requestAnimationFrame(() => {
      const viewport = activityRef.current
      if (!viewport) return

      const changed = lastRevision.current !== revision
      lastRevision.current = revision
      if (changed && follow.current && viewport.scrollHeight > viewport.clientHeight) {
        viewport.scrollTop = viewport.scrollHeight
      }

      const atBottom = isAtBottom(viewport)
      follow.current = atBottom
      setPosition((previous) =>
        atBottom ? 'latest' : changed || previous === 'unread' ? 'unread' : 'earlier'
      )
    })
    return () => cancelAnimationFrame(frame)
  }, [activityRef, revision, reviewing])

  const jumpToLatest = () => {
    const viewport = activityRef.current
    if (!viewport) return

    viewport.scrollTop = viewport.scrollHeight
    viewport.focus({ preventScroll: true })
    follow.current = true
    setPosition('latest')
  }

  return { position, jumpToLatest }
}
