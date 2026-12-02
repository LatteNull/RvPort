import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Button, Pagination } from 'antd'

import {
  getAssessmentConfirmation,
  getAssessmentConfirmationDownloadUrl,
  getAssessmentConfirmations
} from '@/api/project/assessment-review'
import ContentState from '@/components/ContentState'
import { formatDateTime } from '@/utils/display'

import { assessmentReviewQueryKeys as keys } from '../../../assessmentReviewQueryKeys'
import ConfirmationSnapshot from '../../components/ConfirmationSnapshot'

import snapshotStyles from '../../components/ConfirmationSnapshot.module.scss'

export default function ReportConfirmationHistory({
  reportId,
  active = true
}: {
  reportId: string
  active?: boolean
}) {
  const [page, setPage] = useState(1)
  const [selected, setSelected] = useState<string>()
  const [itemPage, setItemPage] = useState(1)
  const list = useQuery({
    queryKey: keys.confirmations(reportId, { page, pageSize: 20 }),
    queryFn: () => getAssessmentConfirmations(reportId, { page, pageSize: 20 }),
    enabled: active
  })
  const params = { page: itemPage, pageSize: 20, scope: 'ALL' as const }
  const detail = useQuery({
    queryKey: keys.confirmation(reportId, selected ?? '', params),
    queryFn: () => getAssessmentConfirmation(reportId, selected ?? '', params),
    enabled: active && Boolean(selected)
  })
  return (
    <section aria-label="历史确认清单">
      <h3 className={snapshotStyles.heading}>确认记录</h3>
      {selected ? (
        <>
          <Button type="text" onClick={() => setSelected(undefined)}>
            返回确认记录
          </Button>
          {detail.isPending ? (
            <ContentState compact kind="loading" description="正在读取确认快照" />
          ) : detail.isError ? (
            <ContentState compact kind="error" description="确认快照读取失败">
              <Button onClick={() => void detail.refetch()}>重试确认快照</Button>
            </ContentState>
          ) : detail.data ? (
            <>
              <p>确认时间：{formatDateTime(detail.data.confirmedAt)}</p>
              <Button
                type="link"
                href={getAssessmentConfirmationDownloadUrl(reportId, selected, 'HTML')}
              >
                下载清单 HTML
              </Button>
              <Button
                type="link"
                href={getAssessmentConfirmationDownloadUrl(reportId, selected, 'JSON')}
              >
                下载清单 JSON
              </Button>
              <ConfirmationSnapshot detail={detail.data} page={itemPage} onPage={setItemPage} />
            </>
          ) : null}
        </>
      ) : list.isPending ? (
        <ContentState compact kind="loading" description="正在读取确认记录" />
      ) : list.isError ? (
        <ContentState compact kind="error" description="确认记录读取失败">
          <Button onClick={() => void list.refetch()}>重试确认记录</Button>
        </ContentState>
      ) : (
        <>
          {list.data?.items.length ? (
            <ul>
              {list.data.items.map((item) => (
                <li key={item.id}>
                  <Button
                    type="link"
                    onClick={() => {
                      setSelected(item.id)
                      setItemPage(1)
                    }}
                  >
                    {formatDateTime(item.confirmedAt)} · 待修复 {item.itemCount} 项 · 草稿版本{' '}
                    {item.draftVersion}
                  </Button>
                </li>
              ))}
            </ul>
          ) : (
            <p>暂无确认记录，草稿尚未确认。</p>
          )}
          {(list.data?.total ?? 0) > 20 ? (
            <Pagination
              size="small"
              current={page}
              pageSize={20}
              total={list.data?.total}
              showSizeChanger={false}
              onChange={setPage}
            />
          ) : null}
        </>
      )}
    </section>
  )
}
