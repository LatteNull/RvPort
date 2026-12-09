import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'

import { isMarkdownFile, markdownMetadata } from './markdownFile'
import MarkdownFileView from './MarkdownFileView'

const metadata = '---\nname: riscv-migrate\ndescription: scan_result.json 和 NO_WORK_NEEDED\n---\n'
const body = [
  '# 迁移说明',
  '',
  '> **架构**与验证',
  '',
  '| 技能 | 职责 |',
  '| --- | --- |',
  '| 迁移 | 验证 |',
  '',
  '~~~json',
  '{"path":"project"}',
  '~~~'
].join('\n')

it('reads a skill as a document and switches back to the exact logged source', async () => {
  render(<MarkdownFileView file="SKILL.md" text={metadata + body} />)
  expect(screen.getByRole('heading', { name: '迁移说明', level: 1 })).toBeVisible()
  expect(screen.getByText('架构').tagName).toBe('STRONG')
  expect(within(screen.getByRole('table')).getByRole('cell', { name: '验证' })).toBeVisible()
  await waitFor(() =>
    expect(screen.getByLabelText('代码块').querySelector('.hljs-attr')).toHaveTextContent('"path"')
  )
  await userEvent.click(screen.getByText('文件元数据', { selector: 'summary' }))
  expect(screen.getByLabelText('文件元数据')).toHaveTextContent('scan_result.json')
  await userEvent.click(screen.getByText('源码'))
  expect(screen.getByLabelText('文件源码').textContent).toBe(metadata + body)
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.getByRole('button', { name: '源码', pressed: true })).toHaveFocus()
  await userEvent.click(screen.getByRole('button', { name: '预览', pressed: false }))
  expect(screen.getByRole('table')).toBeVisible()
  expect(screen.queryByLabelText('文件源码')).toBeNull()
})

it('keeps each file view independent while live output changes', async () => {
  const files = (text: string) => (
    <>
      <MarkdownFileView file="first.md" text={text} />
      <MarkdownFileView file="second.md" text="# Second" />
    </>
  )
  const view = render(files('# First'))
  const [first, second] = screen.getAllByRole('region', { name: '工具输出' }).map((region) => within(region))
  await userEvent.click(first.getByRole('button', { name: '源码' }))
  view.rerender(files('# Updated'))
  expect(first.getByLabelText('文件源码').textContent).toBe('# Updated')
  expect(second.getByRole('heading', { name: 'Second' })).toBeVisible()
})

it('renders an incomplete live fence through the next update and keeps logged HTML inert', async () => {
  const view = render(<MarkdownFileView file="guide.MD" text={'~~~json\n{"a":'} />)
  expect(screen.getByLabelText('代码块')).toHaveTextContent('{"a":')
  view.rerender(
    <MarkdownFileView
      file="guide.MD"
      text={
        '~~~json\n{"a":1}\n~~~\n\n<script>alert(1)</script>\n\n![diagram](https://example.com/test.svg)'
      }
    />
  )
  expect(screen.getByLabelText('代码块')).toHaveTextContent('{"a":1}')
  expect(view.container.querySelector('script, img')).toBeNull()
})

it('recognizes Markdown paths and only splits a delimited header at the beginning', () => {
  expect(isMarkdownFile('dir/doc.MARKDOWN')).toBe(true)
  expect(isMarkdownFile('doc.md/output.json')).toBe(false)
  expect(markdownMetadata('Title\n---\n')).toBe('')
  expect(markdownMetadata('---\nname: unfinished')).toBe('')
  expect(markdownMetadata('\uFEFF---\r\nname: test\r\n...\r\n# Text')).toBe(
    '\uFEFF---\r\nname: test\r\n...\r\n'
  )
})
