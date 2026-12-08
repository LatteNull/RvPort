import { expect, it } from 'vitest'

import { reviewItemTitle } from './findingTitle'

it('only translates recognized scanner titles and preserves authored names', () => {
  const item = {
    title: 'Build Selection Unknown',
    origin: 'SCANNER',
    sourceType: 'KB_FINDING'
  } as const
  expect(reviewItemTitle(item)).toBe('构建选择条件待确认')
  expect(reviewItemTitle({ ...item, origin: 'MANUAL' })).toBe(item.title)
  expect(reviewItemTitle({ ...item, sourceType: 'DEPENDENCY_RESULT' })).toBe(item.title)
  expect(reviewItemTitle({ ...item, title: '项目自定义标题' })).toBe('项目自定义标题')
  expect(reviewItemTitle({ ...item, title: 'New Finding' })).toBe('New Finding')
})

it.each([
  ['X86 Header Reference', 'x86 头文件引用'],
  ['X86 Intrinsic Reference', 'x86 内在函数引用'],
  ['X86 Vector Type Reference', 'x86 向量类型引用'],
  ['Arm64 Cpu Platform Api', 'ARM64 处理器平台 API 调用'],
  ['Missing Riscv Selection Path', '缺少 RISC-V 构建路径'],
  ['X86 Vendor Extension', 'X86 Vendor Extension'],
  ['x86 头文件引用', 'x86 头文件引用']
])('displays historical or current scanner title %s', (title, label) => {
  expect(reviewItemTitle({ title, sourceType: 'KB_FINDING', origin: 'SCANNER' })).toBe(label)
})
