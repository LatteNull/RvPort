import { useEffect, useState } from 'react'

import styles from './index.module.scss'

let colorizer: Promise<typeof import('./colorizeLog')> | undefined
function loadColorizer() {
  return (colorizer ??= import('./colorizeLog').catch((error) => {
    colorizer = undefined
    throw error
  }))
}

interface LogCodeProps {
  text: string
  language?: string
  file?: string
  label: string
  className?: string
}

export default function LogCodeBlock({
  text,
  language = 'plaintext',
  file,
  label,
  className
}: LogCodeProps) {
  const [result, setResult] = useState<{
    text: string
    language: string
    file?: string
    html: string
  }>()

  useEffect(() => {
    let current = true
    loadColorizer()
      .then(({ colorizeLog }) => (current ? colorizeLog(text, language, file) : undefined))
      .then((html) => {
        if (current && html) setResult({ text, language, file, html })
      })
      .catch(() => {
        /* 分词器不可用时继续显示原始日志。 */
      })
    return () => {
      current = false
    }
  }, [text, language, file])

  const html =
    result?.text === text && result.language === language && result.file === file
      ? result.html
      : undefined
  return (
    <pre aria-label={label} className={[styles.block, className].filter(Boolean).join(' ')}>
      {html ? (
        <code className="hljs" dangerouslySetInnerHTML={{ __html: html }} />
      ) : (
        <code className="hljs">{text}</code>
      )}
    </pre>
  )
}
