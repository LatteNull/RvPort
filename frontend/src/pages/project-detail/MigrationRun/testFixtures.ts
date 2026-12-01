import type { AiMigrationRun } from '@/types/project/ai-migration'
import type { ProjectTask } from '@/types/project/task'

export const RUN_TIME = '2026-11-26T09:00:00+08:00'

export function makeMigrationRun(overrides: Partial<AiMigrationRun> = {}): AiMigrationRun {
  return {
    id: 'run-1',
    projectId: 'project-1',
    taskId: 'task-1',
    scanRunId: 'scan-1',
    sourceRevisionId: 'source-1',
    status: 'RUNNING',
    summary: null,
    itemCount: 0,
    doneCount: 0,
    falsePositiveCount: 0,
    pendingCount: 0,
    createdAt: RUN_TIME,
    artifacts: [],
    ...overrides
  }
}

export function makeMigrationTask(overrides: Partial<ProjectTask> = {}): ProjectTask {
  return {
    id: 'task-1',
    projectId: 'project-1',
    type: 'AI_MIGRATION',
    status: 'RUNNING',
    progress: 0,
    message: null,
    createdAt: RUN_TIME,
    queuedAt: RUN_TIME,
    startedAt: RUN_TIME,
    finishedAt: null,
    errorCode: null,
    errorMessage: null,
    resource: { type: 'ai_migration_run', id: 'run-1' },
    ...overrides
  }
}

export const samplePatch = [
  'diff -ruN baseline/a/main.c source/a/main.c',
  '--- baseline/a/main.c\t2026-11-26',
  '+++ source/a/main.c\t2026-11-26',
  '@@ -1,2 +1,2 @@',
  ' line',
  '-a_old',
  '+a_new',
  'diff -ruN baseline/b/main.c source/b/main.c',
  '--- baseline/b/main.c\t2026-11-26',
  '+++ source/b/main.c\t2026-11-26',
  '@@ -1 +1 @@',
  '-b_old',
  '+b_new'
].join('\n')

export const sampleResult = JSON.stringify({
  schemaVersion: 'ai-migration-result.v1',
  expectedCount: 4,
  missingCount: 1,
  unknownIds: [],
  duplicateIds: [],
  entries: [
    { id: 'rule-1', status: 'DONE', files: ['a/main.c'], changeSummary: '改用可移植的位操作' },
    { id: 'rule-2', status: 'NO_WORK_NEEDED', files: ['b/main.c'], reason: '此分支已支持 RISC-V' },
    { id: 'rule-3', status: 'PENDING', files: [], reason: '需核对目标依赖版本' }
  ]
})
