import { type ComponentProps, type ReactNode, useLayoutEffect, useMemo } from 'react'

import RecordViewTitle from '../../StageDrawer/components/RecordViewTitle'

export default function MigrationViewTitle({
  onTitleChange,
  title,
  backLabel,
  onBack,
  disabled
}: ComponentProps<typeof RecordViewTitle> & { onTitleChange?: (title: ReactNode) => void }) {
  const heading = useMemo(
    () => (
      <RecordViewTitle title={title} backLabel={backLabel} onBack={onBack} disabled={disabled} />
    ),
    [title, backLabel, onBack, disabled]
  )
  useLayoutEffect(() => {
    onTitleChange?.(heading)
    return () => onTitleChange?.(null)
  }, [onTitleChange, heading])
  return onTitleChange ? null : heading
}
