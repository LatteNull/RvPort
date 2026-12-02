import { useEffect, useRef, useState } from 'react'

const duration = 140

interface HoverProgress {
  sourceProgress: number
  targetProgress: number
}

// Keep animation local to each edge so pointer movement never remounts the graph's nodes.
export function useWorkflowHover(sourceHovered: boolean, targetHovered: boolean): HoverProgress {
  const [progress, setProgress] = useState<HoverProgress>({
    sourceProgress: 0,
    targetProgress: 0
  })
  const progressRef = useRef(progress)

  useEffect(() => {
    const from = progressRef.current
    const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    const to = {
      sourceProgress: sourceHovered && !reducedMotion ? 1 : 0,
      targetProgress: targetHovered && !reducedMotion ? 1 : 0
    }
    if (from.sourceProgress === to.sourceProgress && from.targetProgress === to.targetProgress)
      return

    if (reducedMotion) {
      const frame = requestAnimationFrame(() => {
        progressRef.current = to
        setProgress(to)
      })
      return () => cancelAnimationFrame(frame)
    }

    const startedAt = performance.now()
    let frame = 0
    const tick = (now: number) => {
      const fraction = Math.min(1, (now - startedAt) / duration)
      const next = {
        sourceProgress: from.sourceProgress + (to.sourceProgress - from.sourceProgress) * fraction,
        targetProgress: from.targetProgress + (to.targetProgress - from.targetProgress) * fraction
      }
      progressRef.current = next
      setProgress(next)
      if (fraction < 1) frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(frame)
  }, [sourceHovered, targetHovered])

  return progress
}
