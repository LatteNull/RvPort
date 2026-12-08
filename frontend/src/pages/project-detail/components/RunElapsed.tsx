import { useEffect, useState } from 'react'

export default function RunElapsed({
  startedAt,
  finishedAt,
  active
}: {
  startedAt?: string | null
  finishedAt?: string | null
  active: boolean
}) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (!startedAt || !active) return
    const tick = () => setNow(Date.now())
    tick()
    const timer = window.setInterval(tick, 1000)
    return () => window.clearInterval(timer)
  }, [startedAt, active])
  if (!startedAt || (!active && !finishedAt)) return null
  const start = Date.parse(startedAt)
  const end = finishedAt ? Date.parse(finishedAt) : now
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null
  const seconds = Math.max(0, Math.floor((end - start) / 1000))
  const minutes = Math.floor(seconds / 60)
  const duration =
    minutes >= 60
      ? `${Math.floor(minutes / 60)} 小时 ${minutes % 60} 分 ${seconds % 60} 秒`
      : `${minutes} 分 ${seconds % 60} 秒`
  return (
    <span>
      {active ? '已运行' : '耗时'} {duration}
    </span>
  )
}
