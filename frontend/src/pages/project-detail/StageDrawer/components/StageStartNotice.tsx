import type { ComponentProps, ReactNode } from 'react'

import StageStateNotice from './StageStateNotice'

type Props = Omit<ComponentProps<typeof StageStateNotice>, 'variant' | 'title'> & {
  ready: boolean
  title: string
  blockedTitle?: string
}

export default function StageStartNotice({
  ready,
  title,
  blockedTitle,
  prerequisites = [],
  primaryAction,
  ...props
}: Props) {
  const missing = prerequisites.filter((item) => !item.ready && !item.optional)
  const single = !ready && missing.length === 1 ? missing[0] : undefined
  let heading: ReactNode = title
  if (!ready) {
    if (blockedTitle) heading = blockedTitle
    else if (single) {
      heading = (
        <>
          <span>{single.label}</span> · <span>{single.value}</span>
        </>
      )
    } else if (missing.length > 1) heading = `还需完成 ${missing.length} 项准备`
  }
  return (
    <StageStateNotice
      {...props}
      startup
      title={heading}
      variant={ready ? 'ready' : 'prerequisite'}
      prerequisites={prerequisites.filter((item) => item !== single)}
      primaryAction={primaryAction ?? single?.action}
      primaryActionInHeader
    />
  )
}
