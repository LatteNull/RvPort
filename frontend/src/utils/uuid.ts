/**
 * 生成请求幂等键等场景的 UUID。
 *
 * `crypto.randomUUID` 仅在安全上下文（HTTPS 或 localhost）暴露；生产部署常以
 * 明文 HTTP + 内网 IP 对外提供（如 http://10.x.x.x:8081），此时该 API 不存在。
 * 这里回退到 `getRandomValues` 手工拼装 v4 UUID（getRandomValues 在非安全上下文
 * 仍然可用）。
 */
export function generateUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  crypto.getRandomValues(bytes)
  // 按 RFC 4122 第 4.2/4.3 段设置 version 与 variant 位
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
