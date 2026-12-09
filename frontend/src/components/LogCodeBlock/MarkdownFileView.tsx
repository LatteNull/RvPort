import { isValidElement, useState } from 'react'
import Markdown, { type Components } from 'react-markdown'
import remarkGfm from 'remark-gfm'

import LogCodeBlock from './index'
import { markdownMetadata } from './markdownFile'

import styles from './index.module.scss'

const components: Components = {
  pre({ children }) {
    if (!isValidElement<{ className?: string; children?: string }>(children)) {
      return <pre>{children}</pre>
    }
    const language = children.props.className?.match(/\blanguage-([^\s]+)/)?.[1]
    return <LogCodeBlock label="代码块" language={language} text={children.props.children ?? ''} />
  },
  // 日志内的资源路径属于任务工作区，预览时只显示图片的替代文字。
  img({ alt }) {
    return <span>{alt}</span>
  },
  a({ href, children }) {
    return href && /^https?:\/\//i.test(href) ? (
      <a href={href} target="_blank" rel="noopener noreferrer">
        {children}
      </a>
    ) : (
      <span>{children}</span>
    )
  }
}

export default function MarkdownFileView({ text, file }: { text: string; file: string }) {
  const [mode, setMode] = useState<'预览' | '源码'>('预览')
  const metadata = markdownMetadata(text)
  return (
    <section aria-label="工具输出" className={styles.markdownFile}>
      <header className={styles.fileHeader}>
        <span title={file}>{file.split(/[\\/]/).pop()}</span>
        <div role="group" aria-label="Markdown 显示方式" className={styles.viewSwitch}>
          {(['预览', '源码'] as const).map((view) => (
            <button
              key={view}
              type="button"
              aria-pressed={mode === view}
              onClick={() => setMode(view)}
            >
              {view}
            </button>
          ))}
        </div>
      </header>
      {mode === '源码' ? (
        <LogCodeBlock label="文件源码" file={file} text={text} />
      ) : (
        <>
          {metadata && (
            <details>
              <summary>文件元数据</summary>
              <LogCodeBlock label="文件元数据" language="yaml" text={metadata} />
            </details>
          )}
          <div className={styles.document}>
            <Markdown remarkPlugins={[remarkGfm]} components={components} skipHtml>
              {text.slice(metadata.length)}
            </Markdown>
          </div>
        </>
      )}
    </section>
  )
}
