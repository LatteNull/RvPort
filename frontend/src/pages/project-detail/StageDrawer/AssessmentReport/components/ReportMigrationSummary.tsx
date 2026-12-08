import { useId, useState } from 'react'
import { Link } from 'react-router'
import { DownOutlined, UpOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Button } from 'antd'

import { getReportMigrationSummary } from '@/api/project/assessment-report'

import { projectMigrationPath } from '../../../projectView'
import { projectQueryKeys } from '../../../queryKeys'

import styles from './ReportMigrationSummary.module.scss'

export default function ReportMigrationSummary({
  projectId,
  reportId
}: {
  projectId: string
  reportId: string
}) {
  const panelId = useId()
  const [open, setOpen] = useState(false)
  const query = useQuery({
    queryKey: projectQueryKeys.reportMigrationSummary(projectId, reportId),
    queryFn: ({ signal }) => getReportMigrationSummary(projectId, reportId, signal),
    enabled: open,
    staleTime: Infinity,
    retry: false
  })
  const summary = query.data
  return (
    <div className={styles.summary}>
      <Button
        type="text"
        aria-controls={panelId}
        aria-expanded={open}
        icon={open ? <UpOutlined aria-hidden /> : <DownOutlined aria-hidden />}
        iconPlacement="end"
        onClick={() => setOpen(!open)}
      >
        报告引用的迁移运行
      </Button>
      <div id={panelId} hidden={!open} className={styles.content}>
        {open &&
          (query.isPending ? (
            <p role="status">正在读取迁移摘要…</p>
          ) : query.isError ? (
            <p role="alert">
              迁移摘要读取失败。
              <Button type="link" onClick={() => void query.refetch()}>
                重新读取
              </Button>
            </p>
          ) : summary ? (
            <p>
              <Link to={projectMigrationPath(projectId, summary.runId, true)}>
                查看迁移运行 {summary.runId.slice(0, 8)}
              </Link>
              {summary.itemCount !== undefined && ` · 共 ${summary.itemCount} 项`}
              {summary.doneCount !== undefined && ` · 已迁移 ${summary.doneCount} 项`}
              {summary.pendingCount !== undefined && ` · 待处理 ${summary.pendingCount} 项`}
            </p>
          ) : (
            <p>这份报告没有关联的迁移运行。</p>
          ))}
      </div>
    </div>
  )
}
