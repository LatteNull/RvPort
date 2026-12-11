import { safeLocalStorage } from '@/utils/localStorage'

export const tourAutoplayEnabled = false
export const demoPauseMs = 5000

export const tourSteps = [
  { id: 'create', title: '新建项目', summary: '建立一个迁移项目' },
  { id: 'assets', title: '源码管理', summary: '上传 ZIP 或从 Git 导入' },
  { id: 'kb', title: '知识库扫描', summary: '定位架构兼容性问题' },
  { id: 'report', title: '结果评估', summary: '复核问题，选出要修的条目' },
  { id: 'manual', title: 'AI 迁移流程', summary: '执行迁移，审阅改动' }
] as const

export type TourStage = (typeof tourSteps)[number]['id']
export type TourScreen = TourStage | 'welcome' | 'form' | 'complete'

export function isWorkspaceStep(screen: TourScreen | null) {
  return tourSteps.some((step) => step.id !== 'create' && step.id === screen)
}

const fallback = new Map<string, boolean>()
const preferenceKey = (userId: string) => `rvport.project-onboarding.opt-out.${userId}`

export function isTourHidden(userId: string) {
  const key = preferenceKey(userId)
  const preference = fallback.get(key) ?? safeLocalStorage.getItem(key)
  if (preference !== null) return preference === true || preference === 'true'

  // 旧版只有主动静音才代表选择不再显示；看过导览或七天提醒都不算。
  const legacy = safeLocalStorage.getItem(`rvport.project-onboarding.v1.${userId}`)
  try {
    return legacy !== null && JSON.parse(legacy)?.muted === true
  } catch {
    return false
  }
}

export function setTourHidden(userId: string, hidden: boolean) {
  const key = preferenceKey(userId)
  safeLocalStorage.setItem(key, String(hidden))
  if (safeLocalStorage.getItem(key) === String(hidden)) fallback.delete(key)
  else fallback.set(key, hidden)
}
