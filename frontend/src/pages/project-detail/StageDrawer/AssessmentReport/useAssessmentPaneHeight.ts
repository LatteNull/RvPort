import { type CSSProperties, type RefObject, useLayoutEffect, useState } from 'react'

export function availableAssessmentHeight(
  bodyHeight: number,
  contentTop: number,
  bottomPadding: number,
  bottomMargin: number
) {
  return Math.max(720, Math.floor(bodyHeight - contentTop - bottomPadding - bottomMargin))
}

export function useAssessmentPaneHeight(
  ref: RefObject<HTMLDivElement | null>,
  expanded: boolean,
  active: boolean
) {
  const [height, setHeight] = useState<number>()
  useLayoutEffect(() => {
    const pane = ref.current
    if (!pane || expanded || !active) return
    let body = pane.parentElement
    while (body && !/auto|scroll/.test(getComputedStyle(body).overflowY)) body = body.parentElement
    if (!body) return
    const scrollBody = body
    const measure = () => {
      const bodyStyle = getComputedStyle(scrollBody)
      const top =
        pane.getBoundingClientRect().top -
        scrollBody.getBoundingClientRect().top +
        scrollBody.scrollTop
      const margin = Number.parseFloat(getComputedStyle(pane.parentElement!).marginBottom) || 0
      const next = availableAssessmentHeight(
        scrollBody.clientHeight,
        top,
        Number.parseFloat(bodyStyle.paddingBottom) || 0,
        margin
      )
      setHeight((previous) => (previous === next ? previous : next))
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(scrollBody)
    window.addEventListener('resize', measure)
    return () => {
      observer.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [expanded, active, ref])
  const style: CSSProperties & { '--review-pane-height'?: string } =
    !expanded && height !== undefined ? { '--review-pane-height': `${height}px` } : {}
  return style
}
