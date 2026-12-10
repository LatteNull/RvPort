import { safeLocalStorage } from '@/utils/localStorage'

export const demoPauseMs = 2000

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

const reminderDelay = 7 * 24 * 60 * 60 * 1000
const fallback = new Map<string, string>()
const storageKey = (userId: string) => `rvport.project-onboarding.v1.${userId}`
const preferenceKey = (userId: string) => `rvport.project-onboarding.opt-out.${userId}`

function read(key: string) {
  return fallback.get(key) ?? safeLocalStorage.getItem(key)
}

function save(key: string, value: string) {
  safeLocalStorage.setItem(key, value)
  if (safeLocalStorage.getItem(key) === value) fallback.delete(key)
  else fallback.set(key, value)
}

export function hasSeenProjectOnboarding(userId: string) {
  const stored = read(storageKey(userId))
  if (!stored) return read(preferenceKey(userId)) === 'true'
  if (stored === 'completed' || stored === 'dismissed') return true
  try {
    const record = JSON.parse(stored)
    return typeof record?.nextShowAt === 'number' && record.nextShowAt > Date.now()
  } catch {
    return false
  }
}

export function rememberProjectOnboarding(userId: string) {
  save(storageKey(userId), JSON.stringify({ nextShowAt: Date.now() + reminderDelay }))
}

export function migrateOnboardingReminder(userId: string) {
  const previous = read(storageKey(userId))
  const legacyPreference = preferenceKey(userId)
  if (
    previous === 'completed' ||
    previous === 'dismissed' ||
    (!previous && read(legacyPreference) === 'true')
  ) {
    rememberProjectOnboarding(userId)
  }
  safeLocalStorage.removeItem(legacyPreference)
}
