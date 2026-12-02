import { describe, expect, it } from 'vitest'

import { reportGenerationFailureText } from './generationPresentation'

describe('report generation failure descriptions', () => {
  it.each([
    [
      'REPORT_AI_REVIEW_INPUT_TOO_LARGE',
      'AI 复核输入超出处理上限。可切换到普通报告，或联系管理员检查 AI 复核输入限制。'
    ],
    ['REPORT_AI_TIMEOUT', 'AI 复核超时，请检查模型连接后重试，或选择普通报告。'],
    [
      'REPORT_AI_SANDBOX_UNAVAILABLE',
      '当前运行环境无法执行 AI 复核，可选择普通报告，或联系管理员检查运行环境。'
    ],
    [
      'REPORT_AI_EXECUTION_FAILED',
      'AI 复核未完成，请检查模型与 Agent 配置后重试，或选择普通报告。'
    ],
    ['REPORT_AI_INPUT_MODIFIED', 'AI 复核输入校验未通过，本次结果未采用，请重新生成。'],
    ['REPORT_AI_OUTPUT_INVALID', 'AI 复核结果未通过校验，请重试或选择普通报告。'],
    ['REPORT_AI_EVIDENCE_INVALID', 'AI 复核依据未通过校验，请重试或选择普通报告。'],
    ['TASK_HANDLER_FAILED', '任务未提供具体失败原因。'],
    [undefined, '任务未提供具体失败原因。'],
    [null, '任务未提供具体失败原因。'],
    ['', '任务未提供具体失败原因。'],
    ['   ', '任务未提供具体失败原因。'],
    ['模型服务不可用', '模型服务不可用'],
    ['  模型服务不可用  ', '模型服务不可用']
  ])('describes %s without exposing an internal code', (message, expected) => {
    expect(reportGenerationFailureText(message)).toBe(expected)
  })
})
