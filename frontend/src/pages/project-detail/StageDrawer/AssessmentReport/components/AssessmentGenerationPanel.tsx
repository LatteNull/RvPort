import { type ReactNode, useEffect, useState } from 'react'
import {
  AppstoreOutlined,
  BookOutlined,
  CheckOutlined,
  ExperimentOutlined,
  SwapOutlined
} from '@ant-design/icons'
import { Alert, Button, Modal, Radio, Spin } from 'antd'

import { getProjectEvaluationReportDownloadUrl } from '@/api/project/assessment-report'
import ContentState from '@/components/ContentState'
import type { AssessmentMode, AssessmentSourceType } from '@/types/project/assessment-review'

import { reportGenerationFailureText } from '../generationPresentation'
import { useAssessmentGeneration } from '../useAssessmentGeneration'
import AssessmentReviewBrowser from './AssessmentReviewBrowser'

import setupStyles from './AssessmentGenerationPanel.module.scss'
import styles from './AssessmentWorkspace.module.scss'

type AnalysisSourceType = Exclude<AssessmentSourceType, 'AI_MIGRATION_RESULT'>

const sourceNames: Record<AnalysisSourceType, string> = {
  KB_FINDING: '知识库扫描',
  DEPENDENCY_RESULT: '依赖分析',
  FLOATING_POINT_FINDING: '浮点分析',
  MEMORY_ORDER_FINDING: '强弱内存序分析'
}

const sourceIcons = {
  KB_FINDING: BookOutlined,
  DEPENDENCY_RESULT: AppstoreOutlined,
  FLOATING_POINT_FINDING: ExperimentOutlined,
  MEMORY_ORDER_FINDING: SwapOutlined
}

export default function AssessmentGenerationPanel({
  projectId,
  active,
  regenerateOnOpen,
  onConfirmedChange,
  onFooterChange,
  onManualRepair
}: {
  projectId: string
  active: boolean
  regenerateOnOpen?: boolean
  onConfirmedChange: (confirmed: boolean) => void
  onFooterChange?: (footer: ReactNode) => void
  onManualRepair?: () => void
}) {
  const generation = useAssessmentGeneration(projectId, active)
  const [chosenMode, setChosenMode] = useState<AssessmentMode>()
  const [regenerating, setRegenerating] = useState(Boolean(regenerateOnOpen))
  const ready = generation.readiness.data
  const assignment = generation.modelAssignments.data?.find(
    (item) => item.stage === 'REPORT_AI_REVIEW'
  )
  const configured = Boolean(assignment?.modelProfileId && assignment?.agentRuntimeId)
  const report = generation.report.data
  const mode = chosenMode ?? ready?.recommendedMode ?? 'STANDARD'
  const currentRun = generation.latest.data?.currentReport
  const { status } = generation
  const changingReport = generation.busy || generation.publishing
  const failed = !changingReport && ['FAILED', 'CANCELLED', 'TIMEOUT'].includes(status ?? '')
  const task = generation.task.data
  const taskFailure =
    task && task.status === status ? task.errorMessage?.trim() || task.message : null
  const failureMessage = reportGenerationFailureText(taskFailure)
  useEffect(() => {
    onConfirmedChange(false)
  }, [onConfirmedChange])
  const choices = (
    <div className={setupStyles.modeChoices}>
      <h3>报告生成方式</h3>
      <Radio.Group
        aria-label="报告生成方式"
        value={mode}
        onChange={(event) => setChosenMode(event.target.value as AssessmentMode)}
      >
        <Radio value="STANDARD" aria-label="普通报告">
          <span className={setupStyles.modeTitle}>普通报告</span>
          <span className={setupStyles.modeDescription}>汇总原始扫描发现，保留人工复核。</span>
        </Radio>
        <Radio value="AI_ENHANCED" aria-label="AI 增强报告">
          <span className={setupStyles.modeTitle}>
            AI 增强报告
            {ready?.aiBlockers?.length ? <small>暂不可用</small> : null}
          </span>
          <span className={setupStyles.modeDescription}>
            结合源码逐项复核，补充问题依据与建议。
          </span>
        </Radio>
      </Radio.Group>
      {mode === 'AI_ENHANCED' ? (
        <div className={setupStyles.modelNote}>
          <p>
            {ready?.aiBlockers?.length
              ? ready.aiBlockers.map((blocker) => blocker.message).join('；')
              : '将使用以下模型与 Agent 执行本次复核。'}
          </p>
          {configured ? (
            <p>
              <span>
                模型：{assignment?.modelProfile?.name ?? '已绑定 Profile'}
                {assignment?.modelProfile?.model ? `（${assignment.modelProfile.model}）` : ''}
              </span>
              <br />
              <span>Agent：{assignment?.agentRuntime?.name ?? '已绑定 Agent'}</span>
            </p>
          ) : null}
          {generation.modelAssignments.isPending ? (
            <p>正在读取模型与 Agent 配置…</p>
          ) : generation.modelAssignments.isError ? (
            <p>配置详情暂时读取失败，请前往模型配置查看。</p>
          ) : null}
          <Button type="link" size="small" href="/settings/models#REPORT_AI_REVIEW-title">
            {generation.modelAssignments.isError
              ? '查看配置'
              : configured
                ? '修改配置'
                : generation.modelAssignments.isPending
                  ? '查看配置'
                  : '立即配置'}
          </Button>
        </div>
      ) : null}
    </div>
  )
  const submit = async () => {
    const created = await generation.generate(mode)
    if (created) setRegenerating(false)
  }
  const feedback = (
    <>
      {changingReport ? (
        <section
          className={currentRun ? setupStyles.regenerationProgress : styles.entryProgress}
          role="status"
          aria-live="polite"
        >
          <strong>
            <Spin size="small" />{' '}
            {generation.publishing
              ? '正在载入新报告'
              : currentRun
                ? '正在重新生成评估报告'
                : '正在生成评估报告'}
          </strong>
          {generation.publishing ? null : (
            <p>{generation.task.data?.message ?? '正在汇总分析结果并整理问题依据，请稍候。'}</p>
          )}
        </section>
      ) : null}
      {failed ? (
        <Alert
          type="error"
          showIcon
          title="最近一次报告生成未成功"
          description={
            <>
              <div>{failureMessage}</div>
              {currentRun ? <div>上一份成功报告仍可查看和下载。</div> : null}
            </>
          }
        />
      ) : null}
      {generation.task.isError ? (
        <ContentState kind="error" description="任务状态暂时不可用，请重试读取。">
          <Button onClick={() => void generation.task.refetch()}>重试任务状态</Button>
        </ContentState>
      ) : null}
    </>
  )
  if (generation.loading)
    return <ContentState kind="loading" description="正在读取报告与生成资格" />
  if (generation.invalidReadiness || generation.readiness.isError || generation.latest.isError) {
    return (
      <ContentState kind="error" description="报告生成条件读取失败，请重新加载。">
        <Button onClick={() => void generation.refresh()}>重新加载</Button>
      </ContentState>
    )
  }
  if (!currentRun) {
    const analysisSources =
      ready?.sources.filter(
        (source): source is typeof source & { type: AnalysisSourceType } =>
          source.type !== 'AI_MIGRATION_RESULT'
      ) ?? []
    return (
      <section aria-label="结果评估入口" className={setupStyles.setup}>
        <header className={setupStyles.intro}>
          <h2>生成结果评估报告</h2>
          <p>汇总当前源码版本的分析结果，整理需要复核与修复的问题。</p>
        </header>
        <div className={setupStyles.setupLayout}>
          <section className={setupStyles.sources} aria-label="本次可用的分析结果">
            <div className={setupStyles.sectionHeading}>
              <h3>本次可用的分析结果</h3>
              <span>
                {analysisSources.filter((source) => source.available).length} /{' '}
                {analysisSources.length} 项就绪
              </span>
            </div>
            <ul className={setupStyles.sourceList}>
              {analysisSources.map((source) => {
                const Icon = sourceIcons[source.type]
                return (
                  <li
                    key={source.type}
                    className={source.available ? setupStyles.sourceReady : undefined}
                  >
                    <span className={setupStyles.sourceIcon}>
                      <Icon aria-hidden />
                    </span>
                    <span className={setupStyles.sourceName}>{sourceNames[source.type]}</span>
                    <span className={setupStyles.sourceStatus}>
                      {source.available ? (
                        <>
                          <CheckOutlined aria-hidden /> 已完成 · {source.candidateCount} 项候选
                        </>
                      ) : (
                        '未就绪'
                      )}
                    </span>
                  </li>
                )
              })}
            </ul>
            <p className={setupStyles.sourceHint}>至少完成一项分析即可生成；零发现也可生成报告。</p>
          </section>
          {choices}
        </div>
        {generation.preview.isError ? (
          <ContentState kind="error" description="候选预览读取失败。">
            <Button onClick={() => void generation.preview.refetch()}>重试预览</Button>
          </ContentState>
        ) : null}
        {feedback}
        <footer className={setupStyles.actions}>
          <div className={setupStyles.actionHint} aria-live="polite">
            <strong>{ready?.canGenerateStandard ? '分析结果已就绪' : '等待分析结果'}</strong>
            <p>
              {ready?.canGenerateStandard
                ? generation.preview.data
                  ? `本次候选共 ${generation.preview.data.total} 项，可生成当前版本报告。`
                  : '可生成当前源码版本的评估报告。'
                : '完成任一项分析后即可生成。'}
            </p>
          </div>
          <Button
            className={setupStyles.actionButton}
            type="primary"
            disabled={!generation.canGenerate(mode)}
            loading={generation.busy}
            onClick={() => void submit()}
          >
            生成评估报告
          </Button>
        </footer>
      </section>
    )
  }

  return (
    <div className={styles.workspace}>
      <header className={setupStyles.reportHeader} aria-label="报告操作">
        <h2>{changingReport ? '上一份报告' : '报告与问题清单'}</h2>
        <span className={setupStyles.reportId} title={currentRun.reportId}>
          #{currentRun.reportId.slice(0, 8)}
        </span>
        {changingReport ? <span className={setupStyles.reportReadOnly}>只读</span> : null}
        <div className={setupStyles.reportActions}>
          {changingReport ? null : (
            <span>{currentRun.mode === 'AI_ENHANCED' ? 'AI 增强已完成' : '普通报告已生成'}</span>
          )}
          {report ? (
            <>
              <Button
                type="link"
                size="small"
                href={getProjectEvaluationReportDownloadUrl(report.id, 'HTML')}
                target="_blank"
                rel="noopener noreferrer"
              >
                下载 HTML
              </Button>
              <Button
                type="link"
                size="small"
                href={getProjectEvaluationReportDownloadUrl(report.id, 'JSON')}
                target="_blank"
                rel="noopener noreferrer"
              >
                下载 JSON
              </Button>
            </>
          ) : null}
          {!changingReport ? (
            <Button type="link" onClick={() => setRegenerating(true)}>
              重新生成报告
            </Button>
          ) : null}
        </div>
      </header>
      {feedback}
      {generation.report.isPending ? (
        <ContentState kind="loading" description="正在读取固定报告" />
      ) : generation.report.isError ? (
        <ContentState kind="error" description="报告详情读取失败。">
          <Button onClick={() => void generation.report.refetch()}>重新读取报告</Button>
        </ContentState>
      ) : report ? (
        <>
          <AssessmentReviewBrowser
            key={report.id}
            projectId={projectId}
            active={active}
            readOnly={changingReport}
            reportId={report.id}
            sourceRevisionId={report.sourceRevisionId}
            onFooterChange={onFooterChange}
            onConfirmedChange={onConfirmedChange}
            onManualRepair={onManualRepair}
            currentFixList={generation.latest.data?.currentFixList}
            qualificationFresh={
              active &&
              !generation.latest.isFetching &&
              !generation.latest.isError &&
              generation.latest.data?.freshness === 'CURRENT'
            }
            onDraftChange={() => generation.refresh()}
          />
        </>
      ) : null}
      <Modal
        open={regenerating && !changingReport}
        title="重新生成评估报告"
        okText="生成评估报告"
        confirmLoading={generation.busy}
        okButtonProps={{ disabled: !generation.canGenerate(mode) }}
        onCancel={() => setRegenerating(false)}
        onOk={() => void submit()}
      >
        {choices}
      </Modal>
    </div>
  )
}
