import { useState } from 'react'
import { Button, Pagination, Tag } from 'antd'

import type { FixListConfirmationDetail } from '@/types/project/assessment-review'

import { confirmedReviewItem } from '../../assessmentConfirmation'
import { reviewItemTitle } from '../utils/findingTitle'

import styles from './ConfirmationSnapshot.module.scss'

const sources: Record<string, string> = {
  KB_FINDING: '知识库扫描',
  DEPENDENCY_RESULT: '依赖分析',
  FLOATING_POINT_FINDING: '浮点分析',
  MEMORY_ORDER_FINDING: '内存序分析'
}
const states: Record<string, string> = {
  PENDING_REVIEW: '待复核',
  TO_FIX: '待修复',
  EXCLUDED: '已排除'
}
function Evidence({ label, value }: { label: string; value: Record<string, unknown> | null }) {
  if (!value || !Object.keys(value).length) return null
  const labels: Record<string, string> = {
    description: '说明',
    evidence: '证据',
    reason: '判断依据',
    repairReason: '修复原因',
    suggestion: '修复建议',
    snippet: '源码片段'
  }
  return (
    <section>
      <h4>{label}</h4>
      <dl>
        {Object.entries(labels)
          .filter(([key]) => typeof value[key] === 'string')
          .map(([key, name]) => (
            <div key={key}>
              <dt>{name}</dt>
              <dd>{String(value[key])}</dd>
            </div>
          ))}
      </dl>
      <details>
        <summary>查看完整依据</summary>
        <pre>{JSON.stringify(value, null, 2)}</pre>
      </details>
    </section>
  )
}
export default function ConfirmationSnapshot({
  detail,
  page,
  onPage
}: {
  detail: FixListConfirmationDetail
  page: number
  onPage: (page: number) => void
}) {
  const [selected, setSelected] = useState<string>()
  const row = detail.items.find((item) => item.itemId === selected) ?? detail.items[0]
  const selectedItemId = row?.itemId
  const item = row ? confirmedReviewItem(row) : undefined
  return (
    <div className={styles.snapshot} aria-label="已确认清单快照">
      <p>
        {detail.itemCount === 0 ? '已确认无需修复。' : `已确认待修复 ${detail.itemCount} 项。`} ·
        快照只读{!detail.availableForCurrentWorkflow ? ' · 当前已不可用于后续流程' : ''}
      </p>
      {detail.items.length ? (
        <div className={styles.layout}>
          <ul>
            {detail.items.map((row) => {
              const item = confirmedReviewItem(row)
              return (
                <li key={row.itemId}>
                  <Button
                    type="text"
                    aria-pressed={row.itemId === selectedItemId}
                    onClick={() => setSelected(row.itemId)}
                  >
                    {item ? reviewItemTitle(item) : '快照条目不完整'} ·{' '}
                    {states[row.reviewState]}
                  </Button>
                </li>
              )
            })}
          </ul>
          <article aria-label="快照问题详情">
            {item ? (
              <>
                <h3>{reviewItemTitle(item)}</h3>
                <Tag>
                  {item.origin === 'MANUAL'
                    ? '人工补充'
                    : (sources[item.sourceType ?? ''] ?? '扫描发现')}
                </Tag>
                <Tag>{states[item.reviewState]}</Tag>
                <p>
                  {item.relativePath
                    ? `${item.relativePath}${item.startLine ? `:${item.startLine}` : ''}`
                    : '无源码定位'}
                </p>
                {item.exclusionReason ? (
                  <section>
                    <h4>排除原因</h4>
                    <p>{item.exclusionReason}</p>
                  </section>
                ) : null}
                {item.origin !== 'MANUAL' ? (
                  <Evidence label="原始证据" value={item.originalEvidence ?? null} />
                ) : null}
                <Evidence label="AI 复核依据" value={item.aiReview} />
                <Evidence
                  label="人工说明"
                  value={
                    item.manualDetails ??
                    (item.origin === 'MANUAL' ? (item.originalEvidence ?? null) : null)
                  }
                />
                <Evidence label="处置继承" value={item.inheritance} />
              </>
            ) : (
              <p>此条快照不完整，可下载清单查看。</p>
            )}
          </article>
        </div>
      ) : (
        <p>本次确认没有问题条目。</p>
      )}
      {detail.total > 20 ? (
        <Pagination
          size="small"
          current={page}
          pageSize={20}
          total={detail.total}
          showSizeChanger={false}
          onChange={(page) => onPage(page)}
        />
      ) : null}
    </div>
  )
}
