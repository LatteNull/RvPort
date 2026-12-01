import { projectAssessmentPath, projectViewPath } from '../projectView'

export const migrationIssueByCode: Record<
  string,
  { text: string; target: 'assets' | 'report' | 'models'; label: string }
> = {
  SOURCE_REVISION_ACTIVE_NOT_FOUND: {
    text: '请先导入并激活源码版本。',
    target: 'assets',
    label: '前往源码管理'
  },
  AI_MIGRATION_MODEL_NOT_CONFIGURED: {
    text: '请为迁移修复绑定已启用的 Chat Completions 模型和 Agent。',
    target: 'models',
    label: '前往模型配置'
  },
  AI_MIGRATION_REPORT_REQUIRED: {
    text: '请先生成当前源码的评估报告。',
    target: 'report',
    label: '前往评估报告'
  },
  AI_MIGRATION_REPORT_STALE: {
    text: '评估报告已过期，请重新生成后发起迁移。',
    target: 'report',
    label: '重新生成评估'
  },
  AI_MIGRATION_REVIEW_CHANGED: {
    text: '评估报告的待修复条目已变化，请核对后重新发起迁移。',
    target: 'report',
    label: '核对评估报告'
  },
  AI_MIGRATION_NO_ENTRIES: {
    text: '当前评估报告的待修复条目中没有可提交的迁移项。',
    target: 'report',
    label: '前往评估报告'
  }
}

export function migrationIssueLink(projectId: string, errorCode?: string | null) {
  const issue = migrationIssue(errorCode)
  if (!issue) return
  const to =
    issue.target === 'models'
      ? '/settings/models#AI_MIGRATION-title'
      : errorCode === 'AI_MIGRATION_REPORT_STALE'
        ? projectAssessmentPath(projectId, 'regenerate')
        : projectViewPath(projectId, 'workflow', issue.target)
  return { ...issue, to }
}

export function migrationIssue(errorCode?: string | null) {
  return errorCode && Object.hasOwn(migrationIssueByCode, errorCode)
    ? migrationIssueByCode[errorCode]
    : undefined
}
