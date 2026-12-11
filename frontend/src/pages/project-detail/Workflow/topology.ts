import { PROJECT_PANEL_IDS, type ProjectStageDetailStatus } from '@/types/project'

export type WorkflowStageStatus = ProjectStageDetailStatus

export const WORKFLOW_STAGE_IDS = [
  ...PROJECT_PANEL_IDS,
  'test-comparison',
  'performance-optimization'
] as const

export type WorkflowStageId = (typeof WORKFLOW_STAGE_IDS)[number]

export interface WorkflowStageDefinition {
  id: WorkflowStageId
  order: number
  title: string
  optionalLabel?: string
  status: WorkflowStageStatus
  prerequisiteIds: string[]
}

// 独立扫描分析只要求当前源码；依赖分析仍要求 x86 构建。
export const workflowStages: WorkflowStageDefinition[] = [
  {
    id: 'project',
    order: 1,
    title: '项目基础配置',
    status: 'done',
    prerequisiteIds: []
  },
  {
    id: 'env',
    order: 2,
    title: '环境管理',
    optionalLabel: '可选配置',
    status: 'done',
    prerequisiteIds: ['project']
  },
  {
    id: 'assets',
    order: 3,
    title: '源码管理',
    status: 'done',
    prerequisiteIds: ['project']
  },
  {
    id: 'x86-build',
    order: 5,
    title: 'x86 构建',
    optionalLabel: '可选构建',
    status: 'done',
    prerequisiteIds: ['env', 'assets']
  },
  {
    id: 'rv-dependency-analysis',
    order: 6,
    title: '依赖分析',
    optionalLabel: '按需分析',
    status: 'done',
    prerequisiteIds: ['x86-build']
  },
  {
    id: 'kb',
    order: 7,
    title: '知识库扫描',
    status: 'done',
    prerequisiteIds: ['assets']
  },
  {
    id: 'memory-order-analysis',
    order: 8,
    title: '强弱内存序分析',
    optionalLabel: '按需分析',
    status: 'pending',
    prerequisiteIds: ['assets']
  },
  {
    id: 'floating-point-analysis',
    order: 9,
    title: '浮点精度扫描',
    optionalLabel: '按需分析',
    status: 'pending',
    prerequisiteIds: ['assets']
  },
  {
    id: 'report',
    order: 10,
    title: '结果评估',
    status: 'running',
    // 分析结果可以汇入报告，某一条分析路径未执行不阻塞报告入口。
    prerequisiteIds: []
  },
  {
    id: 'manual',
    order: 11,
    title: 'AI 迁移流程',
    optionalLabel: '按需修复',
    status: 'pending',
    prerequisiteIds: ['report']
  },
  {
    id: 'build',
    order: 12,
    title: '构建验证',
    status: 'pending',
    prerequisiteIds: ['env']
  },
  {
    id: 'test',
    order: 13,
    title: '自动化测试',
    status: 'pending',
    prerequisiteIds: ['build']
  },
  {
    id: 'test-comparison',
    order: 14,
    title: '结果比对',
    status: 'pending',
    prerequisiteIds: []
  },
  {
    id: 'performance-optimization',
    order: 15,
    title: '性能优化',
    status: 'pending',
    prerequisiteIds: []
  },
  {
    id: 'optimize',
    order: 16,
    title: '优化闭环',
    status: 'pending',
    prerequisiteIds: []
  },
  {
    id: 'archive',
    order: 17,
    title: '归档',
    status: 'pending',
    prerequisiteIds: []
  }
]

export const workflowStageById = new Map<string, WorkflowStageDefinition>(
  workflowStages.map((stage) => [stage.id, stage])
)

// Step 仍可访问旧的优化闭环历史，画布按本次迁移的业务关系单独布局。
export const navigationGroups = [
  { id: 'source-data', title: '基础准备', stageIds: ['project', 'env', 'assets'] },
  {
    id: 'source-scan',
    title: '扫描与分析',
    stageIds: [
      'x86-build',
      'rv-dependency-analysis',
      'memory-order-analysis',
      'kb',
      'floating-point-analysis'
    ]
  },
  { id: 'assessment', title: '评估与处理', stageIds: ['report', 'manual'] },
  {
    id: 'optimization-test',
    title: '验证与优化',
    stageIds: ['build', 'test', 'test-comparison', 'optimize', 'archive']
  }
]
