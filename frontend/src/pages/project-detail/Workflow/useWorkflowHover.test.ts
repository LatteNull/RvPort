import { act, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { useWorkflowHover } from './useWorkflowHover'

afterEach(() => vi.restoreAllMocks())

describe('workflow edge hover geometry', () => {
  it('moves endpoints over 140ms and reverses from their current position', () => {
    let frame: FrameRequestCallback | undefined
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation((callback) => {
      frame = callback
      return 1
    })
    vi.spyOn(window, 'cancelAnimationFrame').mockImplementation(() => {})
    vi.spyOn(performance, 'now').mockReturnValue(100)
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: false } as MediaQueryList)
    const { result, rerender } = renderHook(
      ({ source, target }) => useWorkflowHover(source, target),
      { initialProps: { source: false, target: false } }
    )

    rerender({ source: true, target: false })
    act(() => frame?.(170))
    expect(result.current).toEqual({ sourceProgress: 0.5, targetProgress: 0 })
    vi.spyOn(performance, 'now').mockReturnValue(200)
    rerender({ source: false, target: true })
    act(() => frame?.(270))
    expect(result.current).toEqual({ sourceProgress: 0.25, targetProgress: 0.5 })
    act(() => frame?.(340))
    expect(result.current).toEqual({ sourceProgress: 0, targetProgress: 1 })
  })

  it('keeps arrows attached to the unscaled cards with reduced motion', () => {
    const frame = vi.spyOn(window, 'requestAnimationFrame')
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList)
    const { result, rerender } = renderHook(
      ({ source, target }) => useWorkflowHover(source, target),
      { initialProps: { source: false, target: false } }
    )
    rerender({ source: true, target: false })
    expect(result.current).toEqual({ sourceProgress: 0, targetProgress: 0 })
    rerender({ source: false, target: true })
    expect(result.current).toEqual({ sourceProgress: 0, targetProgress: 0 })
    expect(frame).not.toHaveBeenCalled()
  })
})
