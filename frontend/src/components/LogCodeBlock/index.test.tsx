import { act, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'

import { colorizeLog } from './colorizeLog'
import LogCodeBlock from './index'

vi.mock('./colorizeLog', () => ({ colorizeLog: vi.fn() }))

it('keeps new raw output visible until its own syntax colors arrive', async () => {
  let finishFirst!: (html: string) => void
  vi.mocked(colorizeLog).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finishFirst = resolve
      })
  )
  vi.mocked(colorizeLog).mockResolvedValueOnce('<span class="hljs-keyword">new</span>')
  const view = render(<LogCodeBlock label="工具输出" file="doc.md" text="old" />)
  await waitFor(() => expect(colorizeLog).toHaveBeenCalledWith('old', 'plaintext', 'doc.md'))
  view.rerender(<LogCodeBlock label="工具输出" file="main.py" text="new" />)
  const block = screen.getByLabelText('工具输出')
  await waitFor(() => expect(block.querySelector('.hljs-keyword')).toHaveTextContent('new'))
  await act(async () => finishFirst('<span>old</span>'))
  expect(block).toHaveTextContent('new')
})

it('shows escaped original text when a grammar cannot load', async () => {
  vi.mocked(colorizeLog).mockRejectedValue(new Error('offline'))
  render(<LogCodeBlock label="Shell 命令" language="shell" text="<img src=x>" />)
  await waitFor(() => expect(colorizeLog).toHaveBeenCalledWith('<img src=x>', 'shell', undefined))
  expect(screen.getByLabelText('Shell 命令')).toHaveTextContent('<img src=x>')
  expect(screen.getByLabelText('Shell 命令').querySelector('img')).toBeNull()
})
