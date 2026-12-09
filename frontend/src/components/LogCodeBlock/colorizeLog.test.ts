import { expect, it } from 'vitest'

import { colorizeLog } from './colorizeLog'

it.each([
  ['Shell command', undefined, 'shell', '$ echo "$PATH"', '.hljs-built_in'],
  ['tool arguments', undefined, 'json', '{"path":"README.md"}', '.hljs-attr'],
  ['Python', 'src/main.PY', 'plaintext', 'def add(x): return x + 1', '.hljs-keyword'],
  ['C++ header', 'src/inc.h', 'plaintext', 'class Foo {};', '.hljs-keyword'],
  ['CMake', 'dir/CMakeLists.txt', 'plaintext', '# build\nproject(test)', '.hljs-comment'],
  ['Dockerfile', 'test/Dockerfile.dev', 'plaintext', 'FROM alpine', '.hljs-keyword']
])('highlights %s while preserving its text', async (_, file, language, text, token) => {
  const block = document.createElement('code')
  block.innerHTML = (await colorizeLog(text!, language!, file))!
  expect(block.querySelector(token!)).not.toBeNull()
  expect(block.textContent).toBe(text)
})

it('highlights numbered edit hunks without changing their line numbers or code', async () => {
  const patch = '  93 void test() {\n- 94   old();\n+ 94   check<T>();\n+100 }'
  const block = document.createElement('code')
  block.innerHTML = (await colorizeLog(patch, 'diff'))!
  expect(block.textContent).toBe(patch)
  expect(block.querySelector('.hljs-deletion')).toHaveTextContent('- 94   old();', {
    normalizeWhitespace: false
  })
  expect(Array.from(block.querySelectorAll('.hljs-addition'), (line) => line.textContent)).toEqual([
    '+ 94   check<T>();',
    '+100 }'
  ])
})

it('preserves Markdown source and colors JSON within a labelled fence', async () => {
  const text = '# Guide\n\n~~~json\n{"html": "<img src=x>"}\n~~~\n'
  const block = document.createElement('code')
  block.innerHTML = (await colorizeLog(text, 'plaintext', 'docs/SKILL.MD'))!
  expect(block.querySelector('.hljs-section')).toHaveTextContent('Guide')
  expect(block.querySelector('.hljs-attr')).toHaveTextContent('"html"')
  expect(block.querySelector('img')).toBeNull()
  expect(block.textContent).toBe(text)
})

it('handles an unfinished fenced block from a running task', async () => {
  expect(await colorizeLog('~~~json\n{"key":', 'markdown')).toContain('hljs-attr')
})

it('separates skill metadata from headings, emphasis and fenced code in the body', async () => {
  const text = [
    '---',
    'name: riscv-migrate',
    'description: scan_result.json 标记 NO_WORK_NEEDED',
    '---',
    '# 迁移说明',
    '',
    '> **架构**',
    '',
    '~~~json',
    '{"id": "test"}',
    '~~~'
  ].join('\r\n')
  const block = document.createElement('code')
  block.innerHTML = (await colorizeLog(text, 'plaintext', '/skills/SKILL.md'))!
  expect(block.textContent).toBe(text.replaceAll('\r\n', '\n'))
  expect(Array.from(block.querySelectorAll('.hljs-attr'), (node) => node.textContent)).toEqual([
    'name:',
    'description:',
    '"id"'
  ])
  expect(block.querySelector('.hljs-section')).toHaveTextContent('迁移说明')
  expect(block.querySelector('.hljs-emphasis')).toBeNull()
})

it.each(['main.unknown', 'dir.py/file', 'file.ts.bak', ''])(
  'leaves %s as plain text',
  async (file) => {
    expect(await colorizeLog('<img src=x>', 'plaintext', file)).toBeUndefined()
  }
)
