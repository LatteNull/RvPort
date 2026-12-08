import { type ReactNode, useId } from 'react'
import { DownOutlined, RightOutlined } from '@ant-design/icons'

import styles from './PreviousAnalysis.module.scss'

export default function PreviousAnalysis({
  title,
  expanded,
  onToggle,
  children
}: {
  title: string
  expanded: boolean
  onToggle: () => void
  children: ReactNode
}) {
  const id = useId()
  return (
    <section aria-label={title} className={styles.section}>
      <h3>
        <button type="button" aria-expanded={expanded} aria-controls={id} onClick={onToggle}>
          {expanded ? <DownOutlined aria-hidden /> : <RightOutlined aria-hidden />}
          {title}
        </button>
      </h3>
      <div id={id} hidden={!expanded}>
        {expanded && children}
      </div>
    </section>
  )
}
