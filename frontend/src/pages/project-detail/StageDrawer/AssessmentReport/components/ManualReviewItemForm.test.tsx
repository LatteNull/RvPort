import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

import ManualReviewItemForm from './ManualReviewItemForm'

describe('manual review source preview', () => {
  it('shows only selected lines when the half-open range ends at the next line start', () => {
    render(
      <ManualReviewItemForm
        selection={{
          scope: 'source',
          path: 'src/main.c',
          code: 'first\nsecond\n',
          body: {
            fileKey: 'file',
            sourceContentHash: 'hash',
            expectedVersion: 1,
            range: { startLine: 500, endLine: 502, startColumn: 1, endColumn: 1 }
          }
        }}
        disabled={false}
        pending={false}
        submit={vi.fn()}
        draft={{ description: '', repairReason: '' }}
        onDraftChange={vi.fn()}
        complete={vi.fn()}
        cancel={vi.fn()}
      />
    )
    expect(screen.getByText('src/main.c:500–501')).toBeInTheDocument()
  })
})
