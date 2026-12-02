import type { AiMigrationResult, AiMigrationResultEntry } from '@/types/project/ai-migration'

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item) => typeof item === 'string')
}

function isResultEntry(value: unknown): value is AiMigrationResultEntry {
  return (
    isRecord(value) &&
    typeof value.id === 'string' &&
    value.id.trim().length > 0 &&
    (value.status === 'DONE' || value.status === 'NO_WORK_NEEDED' || value.status === 'PENDING') &&
    isStringArray(value.files) &&
    (value.changeSummary === undefined || typeof value.changeSummary === 'string') &&
    (value.reason === undefined || typeof value.reason === 'string')
  )
}

export function parseAiMigrationResult(content: string): AiMigrationResult | undefined {
  let value: unknown
  try {
    value = JSON.parse(content)
  } catch {
    return undefined
  }
  if (
    !isRecord(value) ||
    value.schemaVersion !== 'ai-migration-result.v1' ||
    !isCount(value.expectedCount) ||
    !isCount(value.missingCount) ||
    !isStringArray(value.unknownIds) ||
    !isStringArray(value.duplicateIds) ||
    !Array.isArray(value.entries) ||
    !value.entries.every(isResultEntry) ||
    value.entries.length + value.missingCount !== value.expectedCount ||
    new Set(value.entries.map((entry) => entry.id)).size !== value.entries.length
  ) {
    return undefined
  }
  return {
    expectedCount: value.expectedCount,
    missingCount: value.missingCount,
    unknownIds: value.unknownIds,
    duplicateIds: value.duplicateIds,
    entries: value.entries
  }
}
