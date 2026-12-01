import { expect, it, vi } from 'vitest'

const { request } = vi.hoisted(() => ({
  request: {
    get: vi.fn(),
    post: vi.fn()
  }
}))

vi.mock('../request', () => ({ default: request }))

import { createProjectKnowledgeBaseScan } from './knowledge-base'

it('maps a scoped C scan and removes blank exclusion entries without changing path meaning', async () => {
  await createProjectKnowledgeBaseScan('project', {
    language: ['c'],
    sourceArch: 'x86',
    scope: ' src/core ',
    excludedDirectoryNames: ' build, ,vendor ',
    excludedPaths: '\n third_party/x86 \n\n generated/config \n'
  })
  expect(request.post).toHaveBeenCalledExactlyOnceWith('/projects/project/kb-scans', {
    language: 'c',
    sourceArch: 'x86',
    scanScope: { mode: 'PATHS', paths: ['src/core'] },
    excludePaths: ['build', 'vendor', 'third_party/x86', 'generated/config']
  })
})

it('keeps the preview-only build selection out of the real scan request', async () => {
  await createProjectKnowledgeBaseScan('project', {
    language: ['C/C++'],
    scope: './',
    excludedDirectoryNames: '',
    excludedPaths: '',
    useX86Build: false
  })
  expect(request.post).toHaveBeenCalledExactlyOnceWith('/projects/project/kb-scans', {
    language: 'c,cpp',
    sourceArch: 'x86',
    scanScope: { mode: 'ALL', paths: [] },
    excludePaths: []
  })
})
