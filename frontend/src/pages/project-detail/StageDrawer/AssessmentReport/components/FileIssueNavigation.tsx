import { LeftOutlined, RightOutlined } from '@ant-design/icons'
import { Button, Dropdown } from 'antd'

import type { ReviewItem } from '@/types/project/assessment-review'

import { reviewItemTitle } from '../../utils/findingTitle'
import { fileIssuePageIndices, type ReviewLocation } from '../reviewPresentation'
import type { AssessmentReviewBrowser } from '../useAssessmentReviewBrowser'

import browserStyles from './AssessmentReviewBrowser.module.scss'

export default function FileIssueNavigation({
  browser,
  fileIssues
}: {
  browser: AssessmentReviewBrowser
  fileIssues: Array<{ item: ReviewItem; entry: ReviewLocation }>
}) {
  const seen = new Set<string>()
  const navigationIssues = fileIssues.filter(({ item }) => {
    if (seen.has(item.id)) return false
    seen.add(item.id)
    return true
  })
  const selectedIndex = navigationIssues.findIndex(({ item }) => item.id === browser.itemId)
  const grouped = new Map<number, typeof navigationIssues>()
  for (const entry of navigationIssues) {
    const group = grouped.get(entry.entry.line)
    if (group) group.push(entry)
    else grouped.set(entry.entry.line, [entry])
  }
  const groups = [...grouped.values()]
  const currentGroup = groups.findIndex((group) =>
    group.some(({ item }) => item.id === browser.itemId)
  )
  const navigate = (direction: number) => {
    const target = navigationIssues[selectedIndex + direction]
    if (target) browser.selectLocatedItem(target.item.id, target.entry)
  }
  return browser.fileItems.isPending || browser.fileItems.isError || fileIssues.length > 0 ? (
    <div className={browserStyles.fileIssueNavigation} aria-label="本文件问题导航">
      {browser.fileItems.isError ? (
        <>
          <span>问题定位加载失败</span>
          <Button type="link" size="small" onClick={browser.refresh}>
            刷新问题定位
          </Button>
        </>
      ) : browser.fileItems.isPending ? (
        <span>正在读取本文件全部问题…</span>
      ) : (
        <>
          <span>
            本文件 {browser.fileItems.data?.total} 项 ·{' '}
            {new Set(fileIssues.map(({ entry }) => entry.line)).size} 处定位
          </span>
          <div className={browserStyles.issueStepper}>
            <Button
              type="text"
              size="small"
              aria-label="上一个问题"
              title="上一个问题"
              disabled={selectedIndex <= 0}
              icon={<LeftOutlined aria-hidden />}
              onClick={() => navigate(-1)}
            />
            {fileIssuePageIndices(groups.length, currentGroup).map((index, slot) => {
              if (index === null)
                return (
                  <span key={`gap-${slot}`} aria-hidden>
                    …
                  </span>
                )
              const group = groups[index]
              const target = group[0]
              const line = target.entry.line
              const currentOrdinal = group.findIndex(({ item }) => item.id === browser.itemId)
              const common = {
                className: `${browserStyles.linePage} ${index === currentGroup ? browserStyles.activeLinePage : ''}`,
                'aria-current': index === currentGroup ? ('page' as const) : undefined,
                type: 'button' as const
              }
              if (group.length === 1)
                return (
                  <button
                    key={line}
                    {...common}
                    aria-label={`第 ${line} 行的问题`}
                    data-review-state={target.item.reviewState}
                    title={reviewItemTitle(target.item)}
                    onClick={() => browser.selectLocatedItem(target.item.id, target.entry)}
                  >
                    {line}
                  </button>
                )
              return (
                <Dropdown
                  key={line}
                  trigger={['click']}
                  menu={{
                    selectable: true,
                    selectedKeys: browser.itemId ? [browser.itemId] : [],
                    items: group.map(({ item }, i) => ({
                      key: item.id,
                      label: `${i + 1}. ${reviewItemTitle(item)}`
                    })),
                    onClick: ({ key }) => {
                      const selected = group.find(({ item }) => item.id === key)
                      if (selected) browser.selectLocatedItem(key, selected.entry)
                    }
                  }}
                >
                  <button
                    {...common}
                    aria-haspopup="menu"
                    aria-label={`第 ${line} 行，${group.length} 项问题${currentOrdinal >= 0 ? `，当前第 ${currentOrdinal + 1} 项` : ''}`}
                  >
                    {line} · {currentOrdinal >= 0 ? `${currentOrdinal + 1}/` : ''}
                    {group.length}
                  </button>
                </Dropdown>
              )
            })}
            <Button
              type="text"
              size="small"
              aria-label="下一个问题"
              title="下一个问题"
              disabled={selectedIndex >= navigationIssues.length - 1}
              icon={<RightOutlined aria-hidden />}
              onClick={() => navigate(1)}
            />
          </div>
        </>
      )}
    </div>
  ) : null
}
