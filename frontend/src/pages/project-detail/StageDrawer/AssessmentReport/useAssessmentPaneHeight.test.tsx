import { useRef } from 'react'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it } from 'vitest'

import { availableAssessmentHeight, useAssessmentPaneHeight } from './useAssessmentPaneHeight'

it('uses remaining surface space without the old 640px limit while retaining a usable minimum', () => {
  expect(availableAssessmentHeight(1100, 140, 16, 16)).toBe(928)
  expect(availableAssessmentHeight(700, 140, 16, 16)).toBe(720)
  expect(availableAssessmentHeight(400, 300, 16, 16)).toBe(720)
})
it('resizes a collapsed pane with its scroll surface and leaves expanded content unconstrained by measurement', async () => {
  function Surface({ expanded }: { expanded: boolean }) {
    const ref = useRef<HTMLDivElement>(null)
    const style = useAssessmentPaneHeight(ref, expanded, true)
    return (
      <div data-testid="body" style={{ overflowY: 'auto' }}>
        <div style={{ marginBottom: 16 }}>
          <div data-testid="pane" ref={ref} style={style} />
        </div>
      </div>
    )
  }
  const view = render(<Surface expanded={false} />)
  const body = screen.getByTestId('body')
  const pane = screen.getByTestId('pane')
  Object.defineProperty(body, 'clientHeight', { value: 1000, configurable: true })
  body.getBoundingClientRect = () => ({ top: 50 }) as DOMRect
  pane.getBoundingClientRect = () => ({ top: 190 }) as DOMRect
  fireEvent(window, new Event('resize'))
  await waitFor(() => expect(pane.style.getPropertyValue('--review-pane-height')).toBe('844px'))
  Object.defineProperty(body, 'clientHeight', { value: 800, configurable: true })
  fireEvent(window, new Event('resize'))
  await waitFor(() => expect(pane.style.getPropertyValue('--review-pane-height')).toBe('720px'))
  view.rerender(<Surface expanded />)
  expect(pane.style.getPropertyValue('--review-pane-height')).toBe('')
})
