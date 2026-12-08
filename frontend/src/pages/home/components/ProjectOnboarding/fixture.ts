import type { ReviewFile } from '@/pages/project-detail/MigrationRun/patch'
import type { ProjectKnowledgeBaseFinding } from '@/types/project/knowledge-base'

export const example = {
  source: 'rvport-sample.zip',
  file: 'src/image/blend.cpp',
  line: 42,
  intrinsic: '_mm_add_ps'
}
export const location = `${example.file}:${example.line}`
export const sourceLine = '_mm_storeu_ps(out, _mm_add_ps(_mm_loadu_ps(a), _mm_loadu_ps(b)));'
export const replacement = 'out[i] = a[i] + b[i];'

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
  description: '该调用依赖 x86 SSE 指令，迁移到 RISC-V 时需要替换。',
  descriptionEn: 'This call uses x86 SSE instructions and must be replaced for RISC-V.',
  snippet: sourceLine
}

export const reviewFile: ReviewFile = {
  path: example.file,
  diff: [
    { kind: 'removed', before: example.line, text: sourceLine },
    { kind: 'added', after: example.line, text: 'for (int i = 0; i < 4; ++i) {' },
    { kind: 'added', after: example.line + 1, text: '  ' + replacement },
    { kind: 'added', after: example.line + 2, text: '}' }
  ],
  conclusions: [
    {
      id: 'SSE-001',
      status: 'DONE',
      files: [example.file],
      changeSummary: '已将 x86 专属调用替换为普通 C++ 循环。'
    }
  ]
}

export const scanFinding: ProjectKnowledgeBaseFinding = {
  id: 'sample-sse',
  category: 'SIMD',
  description: evidence.description,
  filePath: example.file,
  lineStart: example.line,
  lineEnd: example.line,
  ruleId: 'SSE-001',
  severity: 'high',
  status: 'DETECTED',
  suggestion: '使用普通 C++ 循环替换 x86 专属调用。',
  symbol: example.intrinsic
}
