import { useState } from 'react'
import {
  DiffOutlined,
  DownOutlined,
  FileDoneOutlined,
  FileTextOutlined,
  UpOutlined
} from '@ant-design/icons'
import { Button } from 'antd'

import type { summarizeMigrationPatch } from '../patch'

import styles from '../index.module.scss'

const PREVIEW_COUNT = 3

function LineCounts({ counts }: { counts: { added: number; removed: number } }) {
  return (
    <span className={styles.lineCounts}>
      <span aria-label={`新增 ${counts.added} 行`}>+{counts.added}</span>
      <span aria-label={`删除 ${counts.removed} 行`}>−{counts.removed}</span>
    </span>
  )
}

export default function ChangeCard({
  patch,
  conclusionCount,
  canReview,
  onReview
}: {
  patch?: ReturnType<typeof summarizeMigrationPatch>
  conclusionCount?: number
  canReview: boolean
  onReview: (path?: string) => void
}) {
  const [expanded, setExpanded] = useState(false)
  const files = patch?.files ?? []
  const remaining = files.length - PREVIEW_COUNT
  const unchanged = Boolean(patch?.totals && !files.length)
  return (
    <section className={styles.changeCard} aria-label="迁移变更">
      <header className={styles.changeHeader}>
        <div className={styles.changeIdentity}>
          <span className={styles.changeIcon} aria-hidden>
            {unchanged ? <FileDoneOutlined /> : <DiffOutlined />}
          </span>
          <div>
            <h3>
              {unchanged
                ? '本次未修改源码'
                : patch?.totals
                  ? `${files.length} 个文件有改动`
                  : '迁移变更'}
            </h3>
            <div className={styles.changeStats}>
              {patch?.totals && files.length > 0 ? <LineCounts counts={patch.totals} /> : null}
              {conclusionCount === undefined ? null : <span>{conclusionCount} 条结论</span>}
            </div>
          </div>
        </div>
        {canReview ? (
          <Button type="primary" onClick={() => onReview()}>
            {unchanged ? '查看结论' : '查看审查'}
          </Button>
        ) : null}
      </header>
      {files.length ? (
        <ul className={styles.changeFiles}>
          {files.slice(0, expanded ? files.length : PREVIEW_COUNT).map(({ path, counts }) => {
            const directoryEnd = path.lastIndexOf('/') + 1
            const filename = path.slice(directoryEnd)
            const directory = path.slice(0, directoryEnd)
            return (
              <li key={path}>
                <button type="button" onClick={() => onReview(path)} aria-label={path} title={path}>
                  <FileTextOutlined aria-hidden />
                  <span className={styles.changePath}>
                    <strong>{filename}</strong>
                    {directory ? <small>{directory}</small> : null}
                  </span>
                  {counts ? <LineCounts counts={counts} /> : null}
                </button>
              </li>
            )
          })}
        </ul>
      ) : null}
      {remaining > 0 ? (
        <Button
          className={styles.changeExpand}
          type="text"
          size="small"
          aria-expanded={expanded}
          icon={expanded ? <UpOutlined aria-hidden /> : <DownOutlined aria-hidden />}
          iconPlacement="end"
          onClick={() => setExpanded(!expanded)}
        >
          {expanded ? '收起文件' : `再显示 ${remaining} 个文件`}
        </Button>
      ) : null}
    </section>
  )
}
