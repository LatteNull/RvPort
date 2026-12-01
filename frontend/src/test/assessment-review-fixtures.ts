import type {
  AssessmentLatest,
  AssessmentReadiness,
  AssessmentRunSummary
} from '@/types/project/assessment-review'

export function createAssessmentRun(
  overrides: Partial<AssessmentRunSummary> = {}
): AssessmentRunSummary {
  return {
    reportId: 'report-1',
    taskId: 'task-1',
    sourceRevisionId: 'source-1',
    generationSequence: 1,
    publishState: 'CURRENT',
    mode: 'STANDARD',
    aiSummary: {},
    status: 'SUCCEEDED',
    title: '评估报告',
    createdAt: '2026-11-20T00:00:00Z',
    draftVersion: 0,
    reviewRevision: 0,
    ...overrides
  }
}
export function createAssessmentLatest(
  overrides: Partial<AssessmentLatest> = {}
): AssessmentLatest {
  return {
    context: { sourceRevisionId: 'source-1' },
    freshness: 'EMPTY',
    currentReport: null,
    latestGeneration: null,
    execution: null,
    result: null,
    regenerationBaseReportId: null,
    regenerationBaseDraftVersion: null,
    currentFixList: {
      available: false,
      reportId: null,
      confirmationId: null,
      draftVersion: null,
      itemCount: 0,
      reasonCode: 'UNCONFIRMED'
    },
    ...overrides
  }
}
export function createAssessmentReadiness(
  overrides: Partial<AssessmentReadiness> = {}
): AssessmentReadiness {
  return {
    sourceRevisionId: 'source-1',
    selectionToken: 'selection',
    canGenerate: true,
    canGenerateStandard: true,
    canGenerateAi: false,
    recommendedMode: 'STANDARD',
    generationInProgress: false,
    aiBlockers: [
      {
        code: 'REPORT_AI_MODEL_NOT_CONFIGURED',
        message: '请配置个人报告复核模型',
        messageEn: 'Configure personal review model',
        recoveryAction: 'OPEN_PERSONAL_MODEL_CONFIGURATION'
      }
    ],
    sources: [
      {
        type: 'KB_FINDING',
        available: true,
        runId: 'scan',
        status: 'SUCCEEDED',
        resultVersion: 'v1',
        executionContext: {},
        finishedAt: null,
        reasonCode: null,
        rawFindingCount: 0,
        candidateCount: 0,
        inheritedExcludedCount: 0,
        aiInputCount: 0
      }
    ],
    regenerationBaseReportId: null,
    regenerationBaseDraftVersion: null,
    currentReport: null,
    latestGeneration: null,
    currentReportId: null,
    latestGenerationId: null,
    currentFixList: {
      available: false,
      reportId: null,
      confirmationId: null,
      draftVersion: null,
      itemCount: 0,
      reasonCode: 'UNCONFIRMED'
    },
    ...overrides
  }
}
