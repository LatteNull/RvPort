import { lazy, Suspense, useCallback, useId, useLayoutEffect, useRef, useState } from 'react'

import type { ProjectWorkflowStatus } from '@/types/project'

import { AssessmentExample, RepairExample, ScanExample, SourceExample } from './examples'
import { type TourScreen, type TourStage, tourSteps } from './model'
import OnboardingSpotlight, { type PlaybackState } from './OnboardingSpotlight'

import styles from './index.module.scss'

const Workflow = lazy(() => import('@/pages/project-detail/Workflow'))

const stageExamples = {
  assets: SourceExample,
  kb: ScanExample,
  report: AssessmentExample,
  manual: RepairExample
}

type PreviewStage = Exclude<TourStage, 'create'>

// 阶段内只播放前端示例，停在最后一个落点等用户切换阶段。
const walkthrough = {
  assets: [
    ['导入项目源码', '可以上传 ZIP，也可以从 Git 仓库导入。首次导入后会建立分析基线。'],
    ['当前分析基线', '接下来的知识库扫描会检查这个版本。']
  ],
  kb: [
    [
      '新建扫描',
      '基础扫描可直接运行。若要生成 AI 增强报告，先在「模型配置」绑定「结果评估 AI 复核」。'
    ],
    ['开始扫描', '确认扫描语言和范围后，开始检查源码。'],
    ['扫描结果', '第 42 行使用了 x86 专属函数。下一阶段将复核这条发现。']
  ],
  report: [
    ['生成评估报告', '把刚才的扫描发现汇入报告。'],
    ['核对源码证据', '对照第 42 行的调用，确认这条问题需要修复。'],
    ['已列入待修复清单', '迁移修复将使用这条已确认的问题。']
  ],
  manual: [
    ['发起迁移', '先在「模型配置」为「迁移修复」绑定模型和 Agent，再根据待修复问题生成代码改动。'],
    ['审阅迁移改动', '对照删除行和新增行，查看这条问题对应的代码改动。']
  ]
} as const

interface StagePreviewProps {
  playback: PlaybackState
  stage: PreviewStage
  onChange: (screen: TourScreen) => void
  onClose: () => void
}

export default function StagePreview({ playback, stage, onChange, onClose }: StagePreviewProps) {
  const stageTitleId = useId()
  const panelRef = useRef<HTMLDivElement>(null)
  const [phase, setPhase] = useState<number | null>(null)
  const [node, setNode] = useState<HTMLElement | null>(null)
  const atEntry = phase === null
  const openStage = (id: string) => {
    if (atEntry && id === stage) setPhase(0)
  }
  const target = useCallback(
    () => panelRef.current?.querySelector<HTMLElement>('[data-tour-action]') ?? document.body,
    []
  )
  useLayoutEffect(() => {
    if (!atEntry) target().scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  }, [atEntry, stage, phase, target])
  const change = (next: TourScreen) => {
    setPhase(null)
    setNode(null)
    onChange(next)
  }
  const index = tourSteps.findIndex((step) => step.id === stage)
  const { title, summary } = tourSteps[index]!
  const previous = tourSteps[index - 1]!
  const next = tourSteps[index + 1]
  const Example = stageExamples[stage]
  const steps = walkthrough[stage]
  const [heading, description] = atEntry
    ? [`点击「${title}」节点`, `从工作台打开「${title}」，就可以${summary}。`]
    : steps[phase]!
  const nextIndex = atEntry ? 0 : phase + 1
  const nextPhase = steps[nextIndex]
  const activeStageIndex = phase === steps.length - 1 ? index + 1 : index
  const workflowStatus: ProjectWorkflowStatus = {
    projectId: 'onboarding-example',
    currentStageId: tourSteps[activeStageIndex]?.id ?? stage,
    activeEdgeIds: [],
    updatedAt: '',
    stages: tourSteps.map(({ id }, position) => ({
      id: id === 'create' ? 'project' : id,
      status: position < activeStageIndex ? 'DONE' : 'PENDING',
      canStart: position === activeStageIndex
    }))
  }

  return (
    <>
      <div className={styles.workspaceGrid} data-example-open={!atEntry}>
        <section className={styles.previewCanvas} aria-label="示例工作台画布">
          <Suspense fallback={null}>
            <Workflow
              workflowStatus={workflowStatus}
              focusRequest={index * 2 + (atEntry ? 0 : 1)}
              onStagePositioned={setNode}
              onStageClick={openStage}
              focusedStageId={stage}
              selectedStageId={stage}
            />
          </Suspense>
        </section>

        {!atEntry && (
          <section className={styles.stagePanel} aria-labelledby={stageTitleId}>
            <header className={styles.stagePanelHeader}>
              <h2 id={stageTitleId}>{title}</h2>
              <span className={styles.exampleLabel}>操作示例</span>
            </header>
            <div key={stage} className={styles.stageExample} ref={panelRef}>
              <Example phase={phase} onPhase={setPhase} />
            </div>
          </section>
        )}
      </div>
      {(!atEntry || node?.dataset.id === stage) && (
        <OnboardingSpotlight
          // 阶段编号保持不变；操作落点变化时让 Tour 重新测量气泡和遮罩。
          key={`${stage}-${phase ?? 'entry'}`}
          index={index}
          placement={atEntry ? 'bottom' : undefined}
          target={atEntry ? node : target}
          heading={heading}
          playback={{
            ...playback,
            previous: atEntry ? undefined : () => setPhase(phase === 0 ? null : phase - 1),
            ...(nextPhase && { next: nextPhase[0], advance: () => setPhase(nextIndex) })
          }}
          description={description}
          onBack={() => change(previous.id)}
          onNext={() => change(next?.id ?? 'complete')}
          onClose={onClose}
        />
      )}
    </>
  )
}
