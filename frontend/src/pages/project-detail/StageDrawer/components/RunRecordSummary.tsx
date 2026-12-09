import type { ReactNode } from 'react'

import styles from './RunRecordSummary.module.scss'

interface RecordField {
  label: string
  value: ReactNode
}

export default function RunRecordSummary({
  title,
  fields
}: {
  title: string
  fields: RecordField[]
}) {
  return (
    <section aria-label={title} className={styles.summary}>
      <h3>{title}</h3>
      <dl>
        {fields.map(({ label, value }) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{value ?? '--'}</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}
