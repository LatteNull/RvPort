import type { ReviewItem } from '@/types/project/assessment-review'

// 旧扫描器把 findingType 转成首字母大写的英文标题，历史报告中可能只保留了标题。
const architectureTitles: Readonly<Record<string, string>> = {
  'Header Reference': '头文件引用',
  'Intrinsic Reference': '内在函数引用',
  'Builtin Reference': '编译器内建函数引用',
  'Vector Type Reference': '向量类型引用',
  'Platform Macro Reference': '平台宏引用',
  'Compiler Flag': '编译选项',
  'Cpu Platform Api': '处理器平台 API 调用',
  'Assembly Instruction': '汇编指令',
  'Register Reference': '寄存器引用',
  'Target Feature': '目标架构特性',
  'Architecture Alias': '架构别名',
  'Comment Hint': '注释线索'
}

const legacyTitles = new Map([
  ['Build Selection Unknown', '构建选择条件待确认'],
  ['Test Selection Unknown', '测试选择条件待确认'],
  ['Architecture Identifier Candidate', '架构标识候选'],
  ['Architecture Enum Candidate', '架构枚举候选'],
  ['Fixed Vector Width Candidate', '固定向量宽度待核查'],
  ['Inline Asm Candidate', '内联汇编待核查'],
  ['Target Attribute Candidate', '目标架构属性待核查'],
  ['Build Inactive X86 Path', '当前构建未启用 x86 路径'],
  ['Build Selected X86 Dependency', '当前构建选中了 x86 依赖'],
  ['Missing Riscv Selection Path', '缺少 RISC-V 构建路径'],
  ['Missing Riscv Family Member', '同组架构实现中缺少 RISC-V 版本'],
  ['Riscv Test Blocker', 'RISC-V 测试受 x86 依赖阻塞'],
  ['X86 Test Guarded', '当前测试已排除 x86 路径'],
  ['Riscv Test Coverage Gap', 'RISC-V 测试覆盖缺口'],
  ['KB Scanner Finding', '扫描问题类型待确认'],
  ['Unknown', '扫描问题类型待确认']
])

for (const [suffix, label] of Object.entries(architectureTitles)) {
  legacyTitles.set(`X86 ${suffix}`, `x86 ${label}`)
  legacyTitles.set(`Arm64 ${suffix}`, `ARM64 ${label}`)
}

export function localizeFindingTitle(title: string) {
  return legacyTitles.get(title) ?? title
}

export function reviewItemTitle(item: Pick<ReviewItem, 'title' | 'origin' | 'sourceType'>) {
  return item.origin === 'SCANNER' && item.sourceType === 'KB_FINDING'
    ? localizeFindingTitle(item.title)
    : item.title
}
