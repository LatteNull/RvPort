const legacyProjectKeyPrefixes = [
  'rvport:assessment-workspace-generated:',
  'rvport:assessment-workspace-confirmed:',
  'rvport:assessment-workspace:',
  'rvport:manual-repair-reverts:'
]

export function clearLegacyLocalStorage(): void {
  try {
    const storage = window.localStorage
    const keys = Array.from({ length: storage.length }, (_, index) => storage.key(index))
    for (const key of keys) {
      if (key && (key === 'auth-storage' || legacyProjectKeyPrefixes.some((p) => key.startsWith(p)))) {
        storage.removeItem(key)
      }
    }
  } catch {
    // 浏览器限制存储访问时，仍允许应用正常启动。
  }
}

export const safeLocalStorage = {
  getItem(key: string): string | null {
    try {
      return window.localStorage.getItem(key)
    } catch {
      return null
    }
  },
  setItem(key: string, value: string): void {
    try {
      window.localStorage.setItem(key, value)
    } catch {
      // 缓存写入失败不阻断已完成的业务操作。
    }
  },
  removeItem(key: string): void {
    try {
      window.localStorage.removeItem(key)
    } catch {
      // 当前内存状态仍由所属 store / 表单更新。
    }
  }
}
