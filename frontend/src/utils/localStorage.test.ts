import { expect, it, vi } from 'vitest'

import { clearLegacyLocalStorage } from './localStorage'

it('clears retired auth and project data while preserving preferences and unrelated keys', () => {
  const preserved = [
    'rvport.remembered-username',
    'rvport.project-onboarding.v1.user-1',
    'rvport:assessment-workspace-settings:project-1',
    'auth-storage-other'
  ]
  for (const key of preserved) localStorage.setItem(key, 'keep')
  localStorage.setItem('auth-storage', 'old user')
  for (const projectId of ['project-1', 'project-2']) {
    for (const prefix of [
      'rvport:assessment-workspace-generated:',
      'rvport:assessment-workspace-confirmed:',
      'rvport:assessment-workspace:',
      'rvport:manual-repair-reverts:'
    ]) {
      localStorage.setItem(prefix + projectId, 'old')
    }
  }
  clearLegacyLocalStorage()
  clearLegacyLocalStorage()
  expect(localStorage.length).toBe(preserved.length)
  for (const key of preserved) expect(localStorage.getItem(key)).toBe('keep')
})

it('allows startup when the browser denies storage access', () => {
  const getter = vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
    throw new DOMException('Storage is disabled', 'SecurityError')
  })
  try {
    expect(clearLegacyLocalStorage).not.toThrow()
  } finally {
    getter.mockRestore()
  }
})
