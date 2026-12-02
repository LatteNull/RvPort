import { Fragment, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Button, Flex } from 'antd'

import { getAssessmentConfirmation, getAssessmentLatest } from '@/api/project/assessment-review'
import ContentState from '@/components/ContentState'

import { currentConfirmedFixList } from '../../assessmentConfirmation'
import { assessmentReviewQueryKeys as keys } from '../../assessmentReviewQueryKeys'
import ConfirmationSnapshot from '../components/ConfirmationSnapshot'
import type { StageDrawerProps } from '../types'

export default function ConfirmedRepairEntry({
  projectId,
  visible,
  onStageChange
}: StageDrawerProps) {
  const [cursor, setCursor] = useState<{ id: string; page: number }>()
  const latest = useQuery({
    queryKey: keys.latest(projectId ?? ''),
    queryFn: () => getAssessmentLatest(projectId ?? ''),
    enabled: visible && Boolean(projectId),
    refetchOnMount: 'always',
    refetchOnWindowFocus: 'always',
    refetchInterval: visible ? 15000 : false
  })
  const fix = latest.data?.currentFixList
  const page = cursor?.id === fix?.confirmationId ? (cursor?.page ?? 1) : 1
  const setPage = (page: number) => {
    if (fix?.confirmationId) setCursor({ id: fix.confirmationId, page })
  }
  const eligible = Boolean(
    !latest.isError &&
    !latest.isFetching &&
    latest.data?.freshness === 'CURRENT' &&
    currentConfirmedFixList(fix) &&
    (fix?.itemCount ?? 0) > 0
  )
  const params = { page, pageSize: 20, scope: 'TO_FIX' as const }
  const detail = useQuery({
    queryKey: keys.confirmation(fix?.reportId ?? '', fix?.confirmationId ?? '', params),
    queryFn: () =>
      getAssessmentConfirmation(fix?.reportId ?? '', fix?.confirmationId ?? '', params),
    enabled: visible && eligible
  })
  const usable =
    eligible &&
    detail.data?.availableForCurrentWorkflow &&
    detail.data.confirmationId === fix?.confirmationId &&
    detail.data.draftVersion === fix?.draftVersion &&
    detail.data.itemCount > 0
  return (
    <Flex gap={12} vertical>
      {visible && projectId && onStageChange ? (
        <section aria-label="提交修复源码">
          <Flex align="center" gap={8} wrap>
            <span>修复后，请在源码管理提交新版本并确认分析基线，再基于新基线扫描。</span>
            <Button type="link" onClick={() => onStageChange('assets')}>
              重新提交源码
            </Button>
          </Flex>
        </section>
      ) : null}
      {latest.isPending || latest.isFetching ? (
        <ContentState kind="loading" description="正在核对当前确认清单" />
      ) : latest.isError ? (
        <ContentState kind="error" description="当前清单读取失败">
          <Button onClick={() => void latest.refetch()}>重新读取清单</Button>
        </ContentState>
      ) : !eligible ? (
        <ContentState
          kind="empty"
          description={
            fix?.reasonCode === 'CONFIRMED_EMPTY'
              ? '当前已确认无需修复。'
              : fix?.reasonCode === 'REPORT_CONTEXT_CHANGED'
                ? '迁移上下文已变化，请重新生成并确认清单。'
                : '请先确认当前版本的待修复清单。'
          }
        >
          <Button onClick={() => onStageChange?.('report')}>前往结果评估</Button>
        </ContentState>
      ) : detail.isPending || detail.isFetching ? (
        <ContentState kind="loading" description="正在读取已确认待修复项" />
      ) : detail.isError ? (
        <ContentState kind="error" description="确认清单读取失败">
          <Button onClick={() => void detail.refetch()}>重试确认清单</Button>
        </ContentState>
      ) : !usable ? (
        <ContentState kind="error" description="该确认清单已失效，请重新核对当前版本。">
          <Button onClick={() => void latest.refetch()}>刷新当前清单</Button>
        </ContentState>
      ) : (
        <Fragment>
          <p>当前有效清单 · 待修复 {fix?.itemCount} 项</p>
          <ConfirmationSnapshot
            key={fix?.confirmationId}
            showSummary={false}
            detail={detail.data!}
            page={page}
            onPage={setPage}
          />
        </Fragment>
      )}
    </Flex>
  )
}
