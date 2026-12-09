import type { ReviewFile } from '@/pages/project-detail/MigrationRun/patch'
import type { ProjectKnowledgeBaseFinding } from '@/types/project/knowledge-base'

export const example = {
  project: '气象站最高温度',
  source: 'weather-station.zip',
  file: 'src/weather/max_temp.S',
  line: 42
}
export const location = `${example.file}:${example.line}`

export const listings = {
  x86: {
    label: 'x86-64',
    startLine: 39,
    instruction: 'cmovl',
    lines: ['max_temp:', '    mov eax, edi', '    cmp eax, esi', '    cmovl eax, esi', '    ret'],
    explanation: '先取早上的温度。如果下午更高，就改用下午的读数。'
  },
  riscv: {
    label: 'RISC-V 64 位 · Zbb 扩展',
    startLine: 41,
    instruction: 'max',
    lines: ['max_temp:', '    max a0, a0, a1', '    ret'],
    explanation: 'max 直接选出两次读数中较高的一个。'
  }
}
export const baseline = {
  commit: 'b7a2e9418c005630d33d4c7023e41c81420a521f',
  parentCommit: null,
  revisionId: 'example-v1',
  sequence: 1,
  origin: 'IMPORT',
  summary: '首次导入源码',
  createdAt: '2026-01-01T08:00:00Z',
  isInitial: true,
  isBaseline: true,
  isHead: true
}

export const evidence = {
  description: 'cmp 和 cmovl 在 x86 上选择较高的有符号温度。迁移后也要正确比较零下读数，例如 −2°C 高于 −9°C。',
  descriptionEn: 'The x86 compare and conditional move select the higher signed temperature. The replacement must also order negative readings correctly.',
  snippet: listings.x86.lines.join('\n')
}

const ruleId = 'DEMO-X86-CMOV'
export const reviewFile: ReviewFile = {
  path: example.file,
  diff: [
    { kind: 'context', before: 39, after: 41, text: listings.x86.lines[0]! },
    ...listings.x86.lines.slice(1, -1).map((text, i) => ({
      kind: 'removed' as const,
      before: 40 + i,
      text
    })),
    { kind: 'added', after: 42, text: listings.riscv.lines[1]! },
    { kind: 'context', before: 43, after: 43, text: listings.riscv.lines[2]! }
  ],
  conclusions: [
    {
      id: ruleId,
      status: 'DONE',
      files: [example.file],
      changeSummary: '目标支持 Zbb。max 直接将较高的有符号温度写入返回值寄存器 a0。'
    }
  ]
}

export const scanFinding: ProjectKnowledgeBaseFinding = {
  id: 'sample-cmov',
  category: 'ASM',
  description: evidence.description,
  filePath: example.file,
  lineStart: example.line,
  lineEnd: example.line,
  ruleId,
  severity: 'high',
  status: 'DETECTED',
  suggestion: '目标启用 Zbb 时，可用 max 实现有符号取大值。',
  symbol: listings.x86.instruction
}
