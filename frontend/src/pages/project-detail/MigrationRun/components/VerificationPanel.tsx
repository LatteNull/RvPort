import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Alert, Button } from 'antd'

import {
  createMigrationVerification,
  getMigrationVerificationArtifactDownloadUrl,
  getMigrationVerifications
} from '@/api/project/ai-migration'
import { useSessionMutation } from '@/hooks/useSessionMutation'
import type { AiMigrationRun, AiMigrationVerification } from '@/types/project/ai-migration'
import { formatDateTime } from '@/utils/display'

import { projectQueryKeys as keys } from '../../queryKeys'
import { TaskLogPanel } from '../../StageDrawer/components/TaskLogPanel'
import { findActiveVerification } from '../runs'

import styles from '../index.module.scss'

/** 后端产物类型（AiMigrationVerifyArtifacts 常量 + _V1 版本后缀）到中文名与下载 kind 的映射。 */
const artifactLabels: Record<string, string> = {
  VERIFY_RESULT: '构建验证结论',
  VERIFY_SCAN_RESULT: '扫描结果副本',
  VERIFY_REPORT: '验证报告集'
}

/** 可下载产物类型 → 下载路由 kind（review fix round 2：结论与报告集可下载，扫描副本不在面板链接）。 */
const downloadableKinds: Record<string, 'verify_result' | 'verify_report'> = {
  VERIFY_RESULT: 'verify_result',
  VERIFY_REPORT: 'verify_report'
}

const verifyStatusLabels = { PASS: '验证通过', PARTIAL: '部分通过', FAIL: '验证失败' } as const
const verifyStatusColors = { PASS: 'success', PARTIAL: 'warning', FAIL: 'error' } as const

function artifactLabel(artifactType: string) {
  return artifactLabels[artifactType.replace(/_V\d+$/, '')] ?? artifactType
}

function VerifySummary({ verification }: { verification: AiMigrationVerification }) {
  const { summary } = verification
  const status = summary?.verifyStatus
  const label = status ? verifyStatusLabels[status] : undefined
  const skipped = summary?.verifyPartial ? (summary.skippedCases ?? 0) : 0
  const ended = verification.status !== 'SUCCEEDED'
  return (
    <div className={styles.verifySummary}>
      <p
        className={styles.verifyConclusion}
        data-status={status && !ended ? verifyStatusColors[status] : 'error'}
      >
        {ended ? '验证失败' : label}
        {skipped > 0 ? <span>（部分验证：{skipped} 个用例已跳过）</span> : null}
      </p>
      {!ended && summary ? (
        <p className={styles.verifyStats}>
          共 {summary.targetCount ?? 0} 个目标，通过 {summary.passedCases ?? 0}，失败{' '}
          {summary.failedCases ?? 0}
          {skipped > 0 ? `，跳过 ${skipped}` : ''}
          {summary.roundsExceeded ? '；部分目标多轮修复仍未收敛，请核对报告' : ''}
          {summary.reportSkipped ? '；报告目录为空，未生成报告' : ''}
        </p>
      ) : null}
      {ended && summary?.failureReason ? (
        <p className={styles.verifyFailure} role="alert">
          失败原因：<code>{summary.failureReason}</code>
        </p>
      ) : null}
      {summary?.finalLine ? (
        <p className={styles.verifyStats}>
          结论行：<code>{summary.finalLine}</code>
        </p>
      ) : null}
      {verification.artifacts.length > 0 ? (
        <ul className={styles.verifyArtifacts} aria-label="验证产物">
          {verification.artifacts.map((artifact) => {
            const baseType = artifact.artifactType.replace(/_V\d+$/, '')
            const downloadKind = downloadableKinds[baseType]
            return (
              <li key={artifact.id}>
                <span>
                  {downloadKind ? (
                    <a
                      href={getMigrationVerificationArtifactDownloadUrl(
                        verification.id,
                        downloadKind
                      )}
                    >
                      {artifactLabel(artifact.artifactType)}
                    </a>
                  ) : (
                    artifactLabel(artifact.artifactType)
                  )}
                </span>
                <span className={styles.verifyArtifactMeta}>
                  {formatDateTime(artifact.createdAt)}
                </span>
              </li>
            )
          })}
        </ul>
      ) : null}
    </div>
  )
}

export default function VerificationPanel({
  projectId,
  migrationRun: run
}: {
  projectId: string
  migrationRun: AiMigrationRun
}) {
  const client = useQueryClient()
  const verificationsQuery = useQuery({
    queryKey: keys.aiMigrationVerifications(projectId, run.id),
    queryFn: ({ signal }) => getMigrationVerifications(projectId, run.id, signal),
    retry: false,
    refetchInterval: (query) => (findActiveVerification(query.state.data) ? 10000 : false)
  })
  const verifications = verificationsQuery.data
  const activeVerify = findActiveVerification(verifications)
  const latest = verifications?.[0]
  const launch = useSessionMutation({
    sessionKey: `migration-verify:${projectId}:${run.id}`,
    active: run.status === 'SUCCEEDED',
    mutationFn: () => createMigrationVerification(projectId, run.id),
    onSuccess: async () => {
      await client.invalidateQueries({
        queryKey: keys.aiMigrationVerifications(projectId, run.id)
      })
    }
  })
  const launchError = launch.isError ? '验证发起失败，请稍后重试。' : undefined
  return (
    <section className={styles.verification} aria-label="AI 构建验证">
      <div className={styles.verifyHeader}>
        <h3>AI 构建验证</h3>
        {activeVerify ? (
          <p className={styles.verifyEmpty}>验证进行中</p>
        ) : !verificationsQuery.isPending ? (
          run.status === 'SUCCEEDED' ? (
            <Button
              size="small"
              loading={launch.isPending}
              onClick={() => launch.mutate(undefined)}
            >
              发起 AI 构建验证
            </Button>
          ) : null
        ) : null}
      </div>
      {launchError ? <Alert type="error" title={launchError} showIcon /> : null}
      {verificationsQuery.isPending ? (
        <p className={styles.verifyEmpty} role="status">
          正在读取 AI 构建验证记录
        </p>
      ) : verificationsQuery.isError ? (
        <p className={styles.verifyEmpty} role="status">
          AI 构建验证记录读取失败，刷新运行后重试。
        </p>
      ) : activeVerify?.taskId ? (
        <div className={styles.verifyLog}>
          <TaskLogPanel
            ariaLabel="AI 构建验证日志"
            className={styles.logs}
            editorClassName={styles.logEditor}
            status={activeVerify.status}
            taskId={activeVerify.taskId}
            title="AI 构建验证日志"
            collapsible
            onTaskCompleted={() => void verificationsQuery.refetch()}
          />
        </div>
      ) : latest ? (
        <VerifySummary verification={latest} />
      ) : (
        <p className={styles.verifyEmpty}>尚未发起 AI 构建验证</p>
      )}
    </section>
  )
}
