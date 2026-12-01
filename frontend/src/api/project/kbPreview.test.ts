import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../request', () => ({
  default: {
    get: vi.fn(),
    post: vi.fn()
  }
}))

import request from '../request'
import { getProjectBuildValidationLatest } from './build-validation'
import { getKbPreviewScene, resetKbPreviewScans } from './kbPreview'
import {
  createProjectKnowledgeBaseScan,
  getProjectKnowledgeBaseScanLatest,
  getProjectKnowledgeBaseScans
} from './knowledge-base'
import { getProjectOverview } from './projects'
import { getProjectStageReadiness } from './workflow'

const config = {
  language: ['C/C++'],
  scope: './',
  excludedDirectoryNames: 'build',
  excludedPaths: ''
}

describe('knowledge-base development preview adapter', () => {
  beforeEach(() => {
    vi.stubEnv('DEV', true)
    vi.stubEnv('VITE_KB_SCAN_PREVIEW', 'true')
    resetKbPreviewScans()
    vi.mocked(request.get).mockReset()
    vi.mocked(request.post).mockReset()
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('uses one fictional Context for the no-build preview without real requests', async () => {
    const projectId = 'kb-preview-base'
    const overview = await getProjectOverview(projectId)
    const readiness = await getProjectStageReadiness(projectId, 'kb')
    const build = await getProjectBuildValidationLatest(projectId, 'SOURCE_ONLY')
    const scan = await getProjectKnowledgeBaseScanLatest(projectId)

    expect(overview.currentContext.activeSourceRevision?.id).toBe('preview-source-1')
    expect(readiness.context.sourceRevisionId).toBe('preview-source-1')
    expect(readiness.prerequisites.map((item) => item.key)).toEqual(['ACTIVE_SOURCE'])
    expect(build.freshness).toBe('EMPTY')
    expect(scan.freshness).toBe('EMPTY')
    expect(request.get).not.toHaveBeenCalled()
  })

  it('automatically records the available build when a preview scan is created', async () => {
    const projectId = 'kb-preview-enhanced'
    const build = await getProjectBuildValidationLatest(projectId, 'SOURCE_ONLY')

    await createProjectKnowledgeBaseScan(projectId, config)
    const scan = await getProjectKnowledgeBaseScanLatest(projectId)
    const history = await getProjectKnowledgeBaseScans(projectId)

    expect(build.result?.id).toBe('preview-x86-build-1')
    expect(scan.result?.inputX86BuildId).toBe(build.result?.id)
    expect(history.items[0]?.id).toBe(scan.result?.id)
    expect(request.post).not.toHaveBeenCalled()
  })

  it('records a base scan when the user declines the available build', async () => {
    const projectId = 'kb-preview-enhanced'
    await createProjectKnowledgeBaseScan(projectId, { ...config, useX86Build: false })
    const scan = await getProjectKnowledgeBaseScanLatest(projectId)

    expect(scan.result?.inputX86BuildId).toBeNull()
    expect(request.post).not.toHaveBeenCalled()
  })

  it('keeps the earlier base scan unchanged when a build appears later', async () => {
    const projectId = 'kb-preview-late'
    const before = await getProjectKnowledgeBaseScanLatest(projectId)
    const build = await getProjectBuildValidationLatest(projectId, 'SOURCE_ONLY')

    expect(before.result?.inputX86BuildId).toBeNull()
    expect(build.result?.id).toBe('preview-x86-build-1')

    await createProjectKnowledgeBaseScan(projectId, config)
    const history = await getProjectKnowledgeBaseScans(projectId)
    expect(history.items.map((item) => item.inputX86BuildId)).toEqual(['preview-x86-build-1', null])
  })

  it('never enables preview in production or falls back after a real request error', async () => {
    vi.stubEnv('DEV', false)
    expect(getKbPreviewScene('kb-preview-base')).toBeNull()
    vi.mocked(request.get).mockRejectedValueOnce(new Error('network unavailable'))

    await expect(getProjectOverview('kb-preview-base')).rejects.toThrow('network unavailable')
    expect(request.get).toHaveBeenCalledOnce()
  })
})
