import type { PageResponse } from '@/types'
import {
  PROJECT_PANEL_IDS,
  type ProjectBuildValidation,
  type ProjectDomainLatest,
  type ProjectOverview,
  type ProjectStageReadiness
} from '@/types/project'
import type {
  ProjectKnowledgeBaseScan,
  ProjectKnowledgeBaseScanConfig
} from '@/types/project/knowledge-base'

export type KbPreviewScene = 'base' | 'enhanced' | 'late'

const previewIds: Record<KbPreviewScene, string> = {
  base: 'kb-preview-base',
  enhanced: 'kb-preview-enhanced',
  late: 'kb-preview-late'
}
const sourceRevisionId = 'preview-source-1'
const x86BuildId = 'preview-x86-build-1'
const timestamp = '2026-11-10T08:00:00Z'
const scans = new Map<string, ProjectKnowledgeBaseScan[]>()

export function getKbPreviewScene(
  projectId: string,
  environment = import.meta.env
): KbPreviewScene | null {
  if (!environment.DEV || environment.VITE_KB_SCAN_PREVIEW !== 'true') return null
  return (
    (Object.keys(previewIds) as KbPreviewScene[]).find(
      (scene) => previewIds[scene] === projectId
    ) ?? null
  )
}

export function isKbPreviewProject(projectId: string) {
  return getKbPreviewScene(projectId) !== null
}

export function isKbPreviewScanId(scanId: string) {
  return (Object.values(previewIds) as string[]).some(
    (projectId) => isKbPreviewProject(projectId) && scanId.startsWith(`${projectId}-scan-`)
  )
}

function currentScans(projectId: string) {
  const existing = scans.get(projectId)
  if (existing) return existing
  const scene = getKbPreviewScene(projectId)
  const initial = scene === 'late' ? [makeScan(projectId, 1, null)] : []
  scans.set(projectId, initial)
  return initial
}

function makeScan(
  projectId: string,
  sequence: number,
  inputX86BuildId: string | null
): ProjectKnowledgeBaseScan {
  return {
    id: `${projectId}-scan-${sequence}`,
    taskId: `${projectId}-task-${sequence}`,
    sourceRevisionId,
    inputX86BuildId,
    kbVersion: 'preview-kb-1',
    scope: { mode: 'ALL', paths: [] },
    status: 'SUCCEEDED',
    currentSourceRevision: true,
    summary: { totalFiles: 8, findingCount: 0 },
    startedAt: timestamp,
    finishedAt: timestamp
  }
}

function build(projectId: string): ProjectBuildValidation {
  return {
    id: x86BuildId,
    projectId,
    taskId: `${projectId}-build-task`,
    sourceRevisionId,
    environmentId: 'preview-env-x86',
    buildScope: 'SOURCE_ONLY',
    sourceDeploymentId: 'preview-deployment',
    environmentConfigVersion: 1,
    currentEnvironmentConfigVersion: 1,
    currentRuntimeEnvironment: true,
    currentSourceRevision: true,
    command: 'make',
    workingDirectory: '/workspace',
    timeoutSeconds: 300,
    exitCode: 0,
    status: 'SUCCEEDED',
    failureCategory: null,
    mergedLogId: null,
    stdoutLogId: null,
    stderrLogId: null,
    startedAt: timestamp,
    finishedAt: timestamp,
    createdAt: timestamp,
    environmentVariables: {},
    bitcode: {
      legacy: false,
      sourceIdentityDigest: null,
      compileContextDigest: null,
      bundleSha256: null,
      available: false,
      status: 'NOT_ATTEMPTED',
      reasonCode: 'NONE',
      schemaVersion: 'preview-1',
      artifactSetId: null,
      toolchainId: null,
      toolchainVersion: null,
      plannedCount: 0,
      succeededCount: 0,
      failedCount: 0,
      skippedCount: 0,
      warningCount: 0,
      totalBytes: 0,
      manifestArtifactId: null,
      bundleArtifactId: null
    },
    environment: { id: 'preview-env-x86', name: '模拟 x86 环境', arch: 'x86_64' }
  }
}

export function getKbPreviewOverview(projectId: string): ProjectOverview {
  const scene = getKbPreviewScene(projectId)
  const hasBuild = scene === 'enhanced' || scene === 'late'
  const latestScan = currentScans(projectId)[0]
  return {
    project: {
      id: projectId,
      name: '知识库扫描模拟预览',
      description: '使用虚构项目数据预览前段流程',
      sourceArch: 'x86_64',
      targetArch: 'riscv64',
      stage: 'SOURCE_IMPORTED',
      status: 'ACTIVE',
      sourceInputType: 'GIT',
      createdBy: 'preview-user',
      createdAt: timestamp,
      updatedAt: timestamp,
      highRiskCount: 0,
      latestScanAt: latestScan?.finishedAt ?? null,
      latestBuildStatus: hasBuild ? 'SUCCEEDED' : null,
      latestTestStatus: null
    },
    currentContext: {
      activeSourceRevision: {
        active: true,
        id: sourceRevisionId,
        type: 'GIT',
        version: 'preview@source-1',
        versionNote: '模拟数据',
        updatedAt: timestamp
      },
      runtimeEnvironments: {
        projectId,
        sourceEnvironment: hasBuild
          ? {
              id: 'preview-env-x86',
              name: '模拟 x86 环境',
              role: 'SOURCE',
              architecture: 'x86_64',
              connectionStatus: 'SUCCESS',
              enabled: true,
              configVersion: 1
            }
          : null,
        targetEnvironment: null,
        version: 1,
        ready: false,
        missing: hasBuild ? ['targetEnvironment'] : ['sourceEnvironment', 'targetEnvironment'],
        updatedBy: null,
        updatedAt: timestamp
      }
    },
    workflow: {
      recommendedStageId: 'kb',
      stages: PROJECT_PANEL_IDS.map((id) => ({
        id,
        reasonCode: '',
        status:
          id === 'project' ||
          id === 'assets' ||
          (hasBuild && ['env', 'x86-build'].includes(id)) ||
          (id === 'kb' && latestScan)
            ? 'DONE'
            : 'PENDING'
      }))
    },
    recentTasks: [],
    latestTaskEventId: 0
  }
}

export function getKbPreviewReadiness(): ProjectStageReadiness {
  return {
    stageId: 'kb',
    context: { sourceRevisionId, runtimeEnvironmentVersion: 1 },
    prerequisites: [
      {
        key: 'ACTIVE_SOURCE',
        status: 'SATISFIED',
        referenceId: sourceRevisionId,
        reasonCode: 'ACTIVE_SOURCE_AVAILABLE',
        details: {}
      }
    ]
  }
}

export function getKbPreviewBuildLatest(
  projectId: string
): ProjectDomainLatest<ProjectBuildValidation> {
  const hasBuild = getKbPreviewScene(projectId) !== 'base'
  return {
    context: { sourceRevisionId, runtimeEnvironmentVersion: 1 },
    freshness: hasBuild ? 'CURRENT' : 'EMPTY',
    execution: null,
    result: hasBuild ? build(projectId) : null
  }
}

export function getKbPreviewScanLatest(
  projectId: string
): ProjectDomainLatest<ProjectKnowledgeBaseScan> {
  const result = currentScans(projectId)[0] ?? null
  return {
    context: { sourceRevisionId, runtimeEnvironmentVersion: 1 },
    freshness: result ? 'CURRENT' : 'EMPTY',
    execution: null,
    result
  }
}

export function getKbPreviewScans(
  projectId: string,
  page: number,
  pageSize: number
): PageResponse<ProjectKnowledgeBaseScan> {
  const all = currentScans(projectId)
  return {
    page,
    pageSize,
    total: all.length,
    hasMore: page * pageSize < all.length,
    items: all.slice((page - 1) * pageSize, page * pageSize)
  }
}

export function getKbPreviewScan(scanId: string) {
  const scan = [...scans.values()].flat().find((item) => item.id === scanId)
  if (!scan) throw new Error('模拟扫描记录不存在')
  return scan
}

export function createKbPreviewScan(projectId: string, config: ProjectKnowledgeBaseScanConfig) {
  void config
  const all = currentScans(projectId)
  const hasBuild = getKbPreviewScene(projectId) !== 'base'
  const result = makeScan(
    projectId,
    all.length + 1,
    hasBuild && config.useX86Build !== false ? x86BuildId : null
  )
  scans.set(projectId, [result, ...all])
  return result
}

export function resetKbPreviewScans() {
  scans.clear()
}
