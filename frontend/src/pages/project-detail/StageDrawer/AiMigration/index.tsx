import { Link } from 'react-router'
import { ArrowRightOutlined, ExclamationCircleOutlined, ReloadOutlined } from '@ant-design/icons'
import { Alert, Button, Flex, Pagination, Spin } from 'antd'

import { formatDateTime, getTaskStatusPresentation } from '@/utils/display'

import { migrationEntry } from '../../MigrationRun/runs'
import { migrationReviewHistoryState, projectMigrationPath } from '../../projectView'
import { useAiMigration } from './useAiMigration'

import styles from './index.module.scss'

const stageActionLabels: Record<string, string> = {
  assets: '前往源码管理',
  report: '前往评估报告'
}

function ContextField({
  label,
  value,
  identifier
}: {
  label: string
  value: string
  identifier?: boolean
}) {
  return (
    <div className={styles.contextField}>
      <dt>{label}</dt>
      <dd title={value}>{identifier ? <code>{value.slice(0, 8)}</code> : value}</dd>
    </div>
  )
}

export default function AiMigration({
  projectId,
  visible,
  onStageChange,
  onOpenRun
}: {
  projectId: string
  visible: boolean
  onStageChange?: (stageId: string) => void
  onOpenRun: (id: string, review?: boolean) => void
}) {
  const model = useAiMigration(projectId, visible, onOpenRun)
  const input = model.source
  const sourceLabel = input?.fileName ?? input?.version ?? '未配置'
  const reportId = model.currentReport?.reportId
  const bindingPlaceholder = model.modelBindingsError
    ? '读取失败'
    : model.modelBindingsLoading
      ? '读取中'
      : '未绑定'
  const run = model.activeRun ?? model.locatedRun
  const recent = !run && !model.isChecking ? model.currentRun : undefined
  const issue = model.submissionError ?? (!model.isChecking ? model.reason : undefined)
  const issueTarget = issue?.target
  const history = model.runs.data
  const historyItems = history?.items.filter((item) => item.projectId === projectId) ?? []
  const visibleRuns =
    recent && !historyItems.some((item) => item.id === recent.id)
      ? [recent, ...historyItems]
      : historyItems

  return (
    <div className={styles.content}>
      <section aria-label="AI 迁移" className={styles.section}>
        <header className={styles.heading}>
          <div>
            <h3>AI 迁移</h3>
            <p>使用评估报告中的待修复条目进行迁移。证据不足时，AI 会先核查。</p>
          </div>
          <Flex className={styles.actions} gap={8} wrap>
            <Button
              aria-label="刷新"
              title="刷新"
              type="text"
              icon={<ReloadOutlined aria-hidden />}
              onClick={model.refresh}
            />
            {run && !model.isCreating ? (
              <Button
                type="primary"
                onClick={() =>
                  run.status === 'SUCCEEDED' ? onOpenRun(run.id, true) : onOpenRun(run.id)
                }
              >
                {migrationEntry(run).actionLabel}
              </Button>
            ) : (
              <Button
                disabled={!model.canCreate}
                loading={model.isCreating}
                type="primary"
                onClick={model.create}
              >
                发起迁移
              </Button>
            )}
          </Flex>
        </header>
        {model.isChecking && (
          <div className={styles.inlineState} role="status">
            <Spin size="small" />
            正在核对迁移条件
          </div>
        )}
        {issue && (
          <div className={styles.requirement} data-error={issue.requestError || undefined}>
            <div className={styles.requirementText} role={issue.requestError ? 'alert' : 'status'}>
              <ExclamationCircleOutlined aria-hidden />
              <span>{issue.text}</span>
            </div>
            {issueTarget === 'models' ? (
              <Link className={styles.textLink} to="/settings/models">
                前往模型配置 <ArrowRightOutlined aria-hidden />
              </Link>
            ) : issueTarget && onStageChange ? (
              <Button
                className={styles.requirementAction}
                size="small"
                type="link"
                icon={<ArrowRightOutlined aria-hidden />}
                iconPlacement="end"
                onClick={() => onStageChange(issueTarget)}
              >
                {stageActionLabels[issueTarget]}
              </Button>
            ) : null}
          </div>
        )}
        <div className={styles.context}>
          <section aria-label="迁移输入" className={styles.inputs}>
            <h4>迁移输入</h4>
            <dl>
              <ContextField
                label="源码"
                value={sourceLabel}
                identifier={/^[0-9a-f]{12,64}$/i.test(sourceLabel)}
              />
              <ContextField
                label="评估报告"
                value={reportId ?? '尚未生成'}
                identifier={Boolean(reportId)}
              />
            </dl>
          </section>
          <section aria-label="执行配置" className={styles.execution}>
            <h4>执行配置</h4>
            <dl>
              <ContextField label="迁移模型" value={model.profile?.name ?? bindingPlaceholder} />
              <ContextField label="Agent" value={model.runtime?.name ?? bindingPlaceholder} />
            </dl>
          </section>
          {model.counts && !model.isChecking && (
            <p className={styles.scope}>
              <strong>本次提交范围</strong>
              <span>
                {`待修复 ${model.counts.selectedCount} 条，可提交 ${model.counts.projectableCount} 条，暂不可提交 ${model.counts.blockedCount} 条`}
                {model.counts.blockedCount > 0
                  ? '。人工补充或无法定位到源码的条目会被跳过。'
                  : null}
                {model.counts.selectedCount >
                model.counts.projectableCount + model.counts.blockedCount
                  ? '。报告中的重复问题合并为一条迁移任务项。'
                  : null}
              </span>
            </p>
          )}
        </div>
      </section>

      <section aria-label="迁移运行历史" className={styles.section}>
        <h3>运行历史</h3>
        {model.historyError && (
          <Alert
            title="迁移运行记录读取失败。"
            showIcon
            type="error"
            action={
              <Button size="small" onClick={() => void model.refreshRuns()}>
                重试
              </Button>
            }
          />
        )}
        {visibleRuns.length > 0 ? (
          <ul className={styles.history}>
            {visibleRuns.map((item) => {
              const status = getTaskStatusPresentation(item.status)
              const entry = migrationEntry(item)
              const isRecent = item.id === recent?.id
              return (
                <li key={item.id} data-recent={isRecent || undefined}>
                  <div className={styles.historyDetails}>
                    <div className={styles.historyIdentity}>
                      <span className={styles.historyStatus} data-status={status.color}>
                        {status.label}
                      </span>
                      <time dateTime={item.createdAt}>{formatDateTime(item.createdAt)}</time>
                    </div>
                    {isRecent ? (
                      <span className={styles.recentLabel} title={entry.hint}>
                        当前源码最近运行
                      </span>
                    ) : item.sourceRevisionId !== input?.id ? (
                      <span className={styles.historyMeta}>历史源码</span>
                    ) : null}
                  </div>
                  <Link
                    className={styles.textLink}
                    to={projectMigrationPath(projectId, item.id, item.status === 'SUCCEEDED')}
                    state={item.status === 'SUCCEEDED' ? migrationReviewHistoryState : undefined}
                  >
                    {entry.actionLabel} <ArrowRightOutlined aria-hidden />
                  </Link>
                </li>
              )
            })}
          </ul>
        ) : (
          !model.historyError && (
            <div className={styles.inlineState} role="status">
              {model.runs.isPending && <Spin size="small" />}
              {model.runs.isPending ? '正在加载迁移运行' : '还没有发起过 AI 迁移'}
            </div>
          )
        )}
        {history && history.total > history.pageSize && (
          <Pagination
            className={styles.pagination}
            current={model.page + 1}
            pageSize={history.pageSize}
            showSizeChanger={false}
            total={history.total}
            onChange={(page) => model.setPage(page - 1)}
          />
        )}
      </section>
    </div>
  )
}
