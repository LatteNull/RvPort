import { useState } from 'react'
import { ReloadOutlined } from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Alert, Button, Card, Empty, Flex, Pagination, Tag, Tooltip, Typography } from 'antd'

import { getProjectTestComparisons } from '@/api/project/automated-test'
import { formatDateTime, getTaskStatusPresentation } from '@/utils/display'

import { projectQueryKeys } from '../../queryKeys'
import StageSurface from '../components/StageSurface'
import StageViewLoading from '../components/StageViewLoading'
import type { StageDrawerProps } from '../types'

const pageSize = 20

export default function TestComparison({ projectId, visible, onClose }: StageDrawerProps) {
  const [page, setPage] = useState(1)
  const records = useQuery({
    queryKey: projectQueryKeys.testComparisonPage(projectId, page, pageSize),
    queryFn: () => getProjectTestComparisons(projectId ?? '', { page, pageSize }),
    enabled: visible && !!projectId,
    placeholderData: keepPreviousData
  })

  return (
    <StageSurface
      title={{ title: '结果比对' }}
      visible={visible}
      onClose={onClose}
      extra={
        <Tooltip title="刷新比对记录">
          <Button
            type="text"
            aria-label="刷新比对记录"
            icon={<ReloadOutlined />}
            loading={records.isFetching}
            onClick={() => void records.refetch()}
          />
        </Tooltip>
      }
    >
      <Flex vertical gap={12}>
        {records.isError ? (
          <Alert
            showIcon
            type="error"
            title="比对记录加载失败"
            action={
              <Button aria-label="重试加载比对记录" onClick={() => void records.refetch()}>
                重试
              </Button>
            }
          />
        ) : null}
        {records.isLoading ? <StageViewLoading description="正在加载比对记录" /> : null}
        {records.isSuccess && !records.data.items.length ? (
          <Empty description="暂无比对记录。现有比对在双端自动化测试完成后生成。" />
        ) : null}
        {records.data?.items.map((record) => {
          const status = getTaskStatusPresentation(record.status)
          return (
            <Card
              key={record.id}
              size="small"
              title={formatDateTime(record.finishedAt ?? record.createdAt)}
              extra={<Tag color={status.color}>{status.label}</Tag>}
            >
              <Flex vertical gap={4}>
                <Typography.Text>测试批次 {record.testBatchId}</Typography.Text>
                {record.summary ? (
                  <Typography.Paragraph>{record.summary}</Typography.Paragraph>
                ) : null}
                {record.recommendation ? (
                  <Typography.Paragraph>{record.recommendation}</Typography.Paragraph>
                ) : null}
                {record.unavailableCode || record.errorCode ? (
                  <Typography.Text type="warning">此批次未生成可用的比对结果。</Typography.Text>
                ) : null}
              </Flex>
            </Card>
          )
        })}
        {records.data && records.data.total > pageSize ? (
          <Pagination
            current={page}
            pageSize={pageSize}
            total={records.data.total}
            showSizeChanger={false}
            onChange={setPage}
          />
        ) : null}
      </Flex>
    </StageSurface>
  )
}
