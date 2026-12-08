import { useId, useLayoutEffect, useRef, useState } from 'react'
import {
  CheckOutlined,
  ClockCircleOutlined,
  CloseCircleOutlined,
  CodeOutlined,
  EditOutlined,
  RightOutlined
} from '@ant-design/icons'
import { Button, Typography } from 'antd'

import LogCodeBlock from '@/components/LogCodeBlock'
import { formatDateTime } from '@/utils/display'

import {
  type ExecutionEntry,
  summarizeTaskActivity,
  type TaskActivityDetail
} from '../../taskActivity'

import styles from './StageExecution.module.scss'

export type { ExecutionEntry } from '../../taskActivity'

export function ExecutionTime({ date }: { date?: string | null }) {
  if (!date || !Number.isFinite(Date.parse(date))) return null
  const formatted = formatDateTime(date)
  return (
    <time dateTime={date} title={formatted}>
      {formatted.split(' ').at(-1)}
    </time>
  )
}

export function ShellBlock({
  detail,
  highlightCommand = false
}: {
  detail: Extract<TaskActivityDetail, { kind: 'command' }>
  highlightCommand?: boolean
}) {
  const { command, output, exitCode, failed } = detail
  const hasResult = exitCode !== undefined || failed !== undefined
  const isFailure = failed === true || (exitCode !== undefined && exitCode !== 0)
  return (
    <div className={styles.shellBlock}>
      <div className={styles.shellHeader}>
        <span>Shell</span>
        <Typography.Text copyable={{ text: command, tooltips: ['复制命令', '已复制'] }} />
      </div>
      {highlightCommand ? (
        <LogCodeBlock
          label="Shell 命令"
          className={styles.shellCommand}
          language="shell"
          text={`$ ${command}`}
        />
      ) : (
        <pre className={styles.shellCommand}>
          <code>{`$ ${command}`}</code>
        </pre>
      )}
      {output ? (
        <pre className={styles.shellOutput} aria-label="命令输出">
          {output}
        </pre>
      ) : (
        <p className={styles.shellEmpty}>{hasResult || output === '' ? '无输出' : '暂无输出'}</p>
      )}
      {hasResult ? (
        <div className={styles.shellResult} data-failed={isFailure}>
          {exitCode !== undefined ? <span>退出码 {exitCode}</span> : null}
          {isFailure ? <CloseCircleOutlined aria-hidden /> : <CheckOutlined aria-hidden />}
          <span>{isFailure ? '失败' : '成功'}</span>
        </div>
      ) : null}
    </div>
  )
}

export default function ExecutionHistory({
  entries,
  label,
  initiallyOpen = false,
  selectedId,
  previewId,
  onSelectFile
}: {
  entries: ExecutionEntry[]
  label: string
  initiallyOpen?: boolean
  selectedId?: ExecutionEntry['id']
  previewId?: string
  onSelectFile?: (id: ExecutionEntry['id'], trigger: HTMLButtonElement) => void
}) {
  const historyId = useId()
  const [openOverride, setOpenOverride] = useState<boolean>()
  const open = openOverride ?? initiallyOpen

  if (!entries.length) return null

  return (
    <div aria-live="off">
      <button
        className={styles.historyToggle}
        type="button"
        aria-expanded={open}
        aria-controls={historyId}
        onClick={() => setOpenOverride(!open)}
      >
        <RightOutlined className={styles.chevron} aria-hidden />
        <span>{label}</span>
      </button>
      <div className={styles.historyBody} id={historyId} hidden={!open}>
        {open ? (
          <ol aria-label="任务执行记录" className={styles.timeline}>
            {entries.map(({ id, date, message, detail }) => {
              const summary = summarizeTaskActivity(message)
              return (
                <li className={styles.entry} key={id}>
                  <div className={styles.entryContent}>
                    {detail?.kind === 'command' ? (
                      <details className={styles.command}>
                        <summary className={styles.entryLabel}>
                          <CodeOutlined aria-hidden />
                          <span title={summary}>{summary}</span>
                          <RightOutlined className={styles.chevron} aria-hidden />
                        </summary>
                        <ShellBlock detail={detail} />
                      </details>
                    ) : detail?.kind === 'file' ? (
                      <button
                        type="button"
                        className={styles.entryLabel}
                        aria-controls={id === selectedId ? previewId : undefined}
                        aria-pressed={id === selectedId}
                        onClick={(event) => onSelectFile?.(id, event.currentTarget)}
                      >
                        <EditOutlined aria-hidden />
                        <span title={detail.path}>{detail.path}</span>
                        {detail.additions !== undefined ? (
                          <span className={styles.addition}>+{detail.additions}</span>
                        ) : null}
                        {detail.deletions !== undefined ? (
                          <span className={styles.deletion}>−{detail.deletions}</span>
                        ) : null}
                      </button>
                    ) : (
                      <div className={styles.entryLabel}>
                        <ClockCircleOutlined aria-hidden />
                        <span title={summary}>{summary}</span>
                      </div>
                    )}
                  </div>
                  <ExecutionTime date={date} />
                </li>
              )
            })}
          </ol>
        ) : null}
      </div>
    </div>
  )
}

function patchLineKind(line: string) {
  if (line.startsWith('+++ ') || line.startsWith('--- ')) return undefined
  if (line.startsWith('+')) return 'addition'
  if (line.startsWith('-')) return 'deletion'
  return undefined
}

export function ExecutionFilePreview({
  id,
  file,
  onClose
}: {
  id: string
  file: Extract<TaskActivityDetail, { kind: 'file' }>
  onClose: () => void
}) {
  const previewRef = useRef<HTMLElement>(null)
  useLayoutEffect(() => {
    previewRef.current?.focus()
  }, [file])

  return (
    <aside
      ref={previewRef}
      aria-label="文件改动预览"
      id={id}
      className={styles.preview}
      tabIndex={-1}
    >
      <header className={styles.previewHeader}>
        <strong title={file.path}>{file.path}</strong>
        <Button size="small" type="text" onClick={onClose}>
          关闭预览
        </Button>
      </header>
      {file.patch.trim() ? (
        <pre className={styles.code} tabIndex={0} aria-label="代码差异">
          <code>
            {file.patch.split(/\r?\n/).map((line, index) => (
              <span key={index} data-change={patchLineKind(line)}>
                {line}
              </span>
            ))}
          </code>
        </pre>
      ) : (
        <p className={styles.emptyPreview}>此事件暂无代码差异</p>
      )}
    </aside>
  )
}
