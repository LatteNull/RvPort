import type { BackendTask } from '@/api/project/shared'
import { formatFileSize } from '@/utils/display'

const failureMessages: Record<string, string> = {
  REPORT_AI_REVIEW_INPUT_TOO_LARGE:
    'AI 复核输入超出处理上限。可切换到普通报告，或联系管理员检查 AI 复核输入限制。',
  REPORT_AI_TIMEOUT: 'AI 复核超时，请检查模型连接后重试，或选择普通报告。',
  REPORT_AI_SANDBOX_UNAVAILABLE:
    '当前运行环境无法执行 AI 复核，可选择普通报告，或联系管理员检查运行环境。',
  REPORT_AI_EXECUTION_FAILED: 'AI 复核未完成，请检查模型与 Agent 配置后重试，或选择普通报告。',
  REPORT_AI_INPUT_MODIFIED: 'AI 复核输入校验未通过，本次结果未采用，请重新生成。',
  REPORT_AI_OUTPUT_INVALID: 'AI 复核结果未通过校验，请重试或选择普通报告。',
  REPORT_AI_EVIDENCE_INVALID: 'AI 复核依据未通过校验，请重试或选择普通报告。',
  REPORT_AI_BUDGET_EXHAUSTED: 'AI 复核已达到执行预算。可切换到普通报告，或联系管理员检查执行限制。',
  REPORT_AI_OUTPUT_LIMIT_EXCEEDED:
    'AI 复核输出超出处理上限。可切换到普通报告，或联系管理员检查输出限制。'
}

export function reportGenerationFailureText(message?: string | null, code?: string | null) {
  const text = message?.trim().split(/\s+\/\s+(?=[A-Za-z])/, 1)[0]
  return (
    failureMessages[code ?? ''] ??
    failureMessages[text ?? ''] ??
    (text && /\p{Script=Han}/u.test(text) ? text : '任务未提供具体失败原因。')
  )
}

const resourceLimitCodes = new Set([
  'REPORT_AI_REVIEW_INPUT_TOO_LARGE',
  'REPORT_AI_BUDGET_EXHAUSTED',
  'REPORT_AI_OUTPUT_LIMIT_EXCEEDED'
])

export function isReportAiResourceFailure(task?: BackendTask) {
  return [task?.errorCode, task?.errorMessage, task?.message].some(
    (code) => code && resourceLimitCodes.has(code.trim())
  )
}

export function reportResourceLimitDetails(diagnostics: BackendTask['diagnostics']) {
  const { actual, limit, limitKind, unit, actualRelation } = diagnostics ?? {}
  if (
    typeof actual !== 'number' ||
    !Number.isFinite(actual) ||
    typeof limit !== 'number' ||
    !Number.isFinite(limit) ||
    actual < 0 ||
    limit <= 0
  )
    return undefined

  const labels: Record<string, string> = {
    ITEM_COUNT: '候选条目数',
    FILE_COUNT: '工作区文件数',
    WORKSPACE_BYTES: '工作区大小',
    ACTIVE_SECONDS: '执行时长',
    OUTPUT_BYTES: '输出大小',
    OUTPUT_RECORD_CHARACTERS: '单条输出长度'
  }
  const units: Record<string, string> = {
    ITEMS: '项',
    FILES: '个',
    SECONDS: '秒',
    CHARACTERS: '字符'
  }
  const label = typeof limitKind === 'string' ? labels[limitKind] : undefined
  const unitLabel = typeof unit === 'string' ? units[unit] : undefined
  if (!label || (unit !== 'BYTES' && !unitLabel)) return undefined
  const format = (value: number) =>
    unit === 'BYTES' ? formatFileSize(value) : `${value.toLocaleString('zh-CN')} ${unitLabel}`
  return `${label}${actualRelation === 'AT_LEAST' ? '至少' : '为'} ${format(actual)}，上限为 ${format(limit)}。`
}
