import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import RunRecordSummary from './RunRecordSummary'

describe('RunRecordSummary', () => {
  it('keeps field order, zero exit codes and a readable missing value', () => {
    render(
      <RunRecordSummary
        title="测试概要"
        fields={[
          { label: '测试状态', value: <strong>完成</strong> },
          { label: '退出码', value: 0 },
          { label: '测试目录', value: null }
        ]}
      />
    )
    const summary = within(screen.getByRole('region', { name: '测试概要' }))
    expect(summary.getByRole('heading')).toHaveTextContent('测试概要')
    expect(summary.getAllByRole('definition').map((item) => item.textContent)).toEqual([
      '完成',
      '0',
      '--'
    ])
  })
})
