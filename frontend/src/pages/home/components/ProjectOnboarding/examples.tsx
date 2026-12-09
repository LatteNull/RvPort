import { useState } from 'react'
import { CheckOutlined } from '@ant-design/icons'
import { Button, Flex, Form, Segmented, Table, Tag } from 'antd'

import StateNotice from '@/components/StateNotice'
import FileReview from '@/pages/project-detail/MigrationRun/components/FileReview'
import { EvidenceText } from '@/pages/project-detail/StageDrawer/AssessmentReport/components/ReviewItemEvidence'
import {
  reviewStateColors,
  reviewStateLabels
} from '@/pages/project-detail/StageDrawer/AssessmentReport/reviewPresentation'
import {
  GitSourceFields,
  UploadSourceFields
} from '@/pages/project-detail/StageDrawer/Assets/components/content'
import { CommitSummary } from '@/pages/project-detail/StageDrawer/Assets/components/SourceCommitHistory'
import { findingColumns } from '@/pages/project-detail/StageDrawer/KnowledgeBase/components/findingColumns'
import { ScanConfig } from '@/pages/project-detail/StageDrawer/KnowledgeBase/components/ScanConfig'
import { initialScanConfig } from '@/pages/project-detail/StageDrawer/KnowledgeBase/types'

import { baseline, evidence, example, listings, location, reviewFile, scanFinding } from './fixture'

import styles from './index.module.scss'
import migration from '@/pages/project-detail/MigrationRun/index.module.scss'
import review from '@/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentReviewBrowser.module.scss'
import assets from '@/pages/project-detail/StageDrawer/Assets/index.module.scss'
import workspace from '@/pages/project-detail/StageDrawer/Assets/workspace.module.scss'

interface ExampleProps {
  phase: number
  onPhase: (phase: number) => void
}

function Entry({
  title,
  description,
  action,
  onClick
}: {
  title: string
  description: string
  action: string
  onClick: () => void
}) {
  return (
    <StateNotice
      align="start"
      startup
      workflowPhase
      compact
      variant="ready"
      title={title}
      description={description}
      headerAction={
        <Button type="primary" data-tour-action onClick={onClick}>
          {action}
        </Button>
      }
    />
  )
}

export function SourceExample({ phase, onPhase }: ExampleProps) {
  const [method, setMethod] = useState('上传 ZIP')
  if (phase === 0)
    return (
      <section className={assets.sourceActions} aria-label="源码导入表单">
        <StateNotice
          align="start"
          variant="ready"
          startup
          title="导入源码"
          description="首次导入成功后会建立分析基线。"
        />
        <Segmented
          aria-label="导入方式"
          value={method}
          options={['上传 ZIP', '从 Git 导入']}
          onChange={setMethod}
        />
        <Form
          layout="vertical"
          disabled
          className={assets.sourceForm}
          initialValues={{
            file: [{ uid: 'sample', name: example.source, status: 'done' }],
            repositoryUrl: 'https://example.org/rvport/weather-station.git',
            ref: 'main'
          }}
        >
          {method === '上传 ZIP' ? <UploadSourceFields /> : <GitSourceFields />}
          <Flex justify="end">
            <Button disabled={false} type="primary" data-tour-action onClick={() => onPhase(1)}>
              {method === '上传 ZIP' ? '上传源码' : '导入 Git 源码'}
            </Button>
          </Flex>
        </Form>
      </section>
    )
  return (
    <div className={workspace.workspace}>
      <section className={workspace.status} aria-label="源码状态">
        <div className={workspace.baselineLine}>
          <span data-tour-action tabIndex={-1}>
            <strong>当前分析基线</strong> v1 ·{' '}
            <code title={baseline.commit}>{baseline.commit.slice(0, 7)}</code>
          </span>
        </div>
      </section>
      <section aria-label="基线源码">
        <h3 className={workspace.sectionTitle}>{example.file}</h3>
        <pre><code>{evidence.snippet}</code></pre>
      </section>
      <section aria-label="版本历史" className={workspace.historyPane}>
        <h3 className={workspace.sectionTitle}>版本历史</h3>
        <ol className={workspace.timeline}>
          <li className={workspace.timelineItem} data-baseline>
            <div className={workspace.commitButton}>
              <CommitSummary commit={baseline} baseline head pending={false} />
            </div>
          </li>
        </ol>
      </section>
    </div>
  )
}

export function ScanExample({ phase, onPhase }: ExampleProps) {
  const [detail, setDetail] = useState(false)
  if (phase === 0)
    return (
      <Entry
        title="可以开始扫描"
        description="扫描当前源码，识别架构相关实现和迁移风险。"
        action="新建扫描"
        onClick={() => onPhase(1)}
      />
    )
  if (phase === 1)
    return (
      <section aria-label="执行知识库扫描">
        <h3>执行知识库扫描</h3>
        <Form
          layout="vertical"
          disabled
          initialValues={{
            ...initialScanConfig,
            language: ['asm'],
            scope: 'src/weather',
            excludedPaths: '',
            useX86Build: false
          }}
        >
          <ScanConfig sourceReady />
        </Form>
        <Flex className={styles.scanFooter} justify="end" gap={12}>
          <Button onClick={() => onPhase(0)}>取消</Button>
          <Button type="primary" data-tour-action onClick={() => onPhase(2)}>
            开始扫描
          </Button>
        </Flex>
      </section>
    )
  return (
    <section aria-label="扫描结果">
      <h3>扫描结果</h3>
      <Table
        rowKey="id"
        pagination={false}
        size="small"
        tableLayout="fixed"
        dataSource={[scanFinding]}
        onRow={() => ({ tabIndex: -1, 'data-tour-action': true })}
        columns={findingColumns(() => setDetail(!detail)).map((column) => ({
          ...column,
          width: undefined,
          fixed: undefined
        }))}
      />
      {detail && (
        <section>
          <h4>{location}</h4>
          <EvidenceText value={evidence} />
        </section>
      )}
    </section>
  )
}

export function AssessmentExample({ phase, onPhase }: ExampleProps) {
  if (phase === 0)
    return (
      <Entry
        title="可以生成评估报告"
        description="知识库扫描已完成，发现 1 条问题。"
        action="生成评估报告"
        onClick={() => onPhase(1)}
      />
    )
  const state = phase === 1 ? 'PENDING_REVIEW' : 'TO_FIX'
  return (
    <section aria-label="复核依据">
      <h3>复核依据</h3>
      <div className={review.evidenceContent}>
        <header className={review.evidenceIdentity}>
          <div className={review.evidenceTitle}>
            <h3>x86 条件移动指令 {listings.x86.instruction}</h3>
            <span data-tour-action={phase === 2 || undefined} tabIndex={-1}>
              <Tag color={reviewStateColors[state]}>{reviewStateLabels[state]}</Tag>
            </span>
          </div>
          {phase === 1 && (
            <Button
              size="small"
              type="primary"
              icon={<CheckOutlined aria-hidden />}
              onClick={() => onPhase(2)}
            >
              设为待修复
            </Button>
          )}
          <div className={review.evidenceMeta}>
            <span>知识库扫描</span>
            <Tag color="volcano">高风险</Tag>
            <code>{location}</code>
          </div>
        </header>
        <section
          className={review.evidenceSection}
          aria-label="源码证据"
          data-tour-action={phase === 1 || undefined}
          tabIndex={-1}
        >
          <h4>原始证据</h4>
          <EvidenceText value={evidence} />
        </section>
      </div>
    </section>
  )
}

export function RepairExample({ phase, onPhase }: ExampleProps) {
  if (phase === 0)
    return (
      <Entry
        title="1 条可迁移"
        description="使用当前评估报告执行 AI 迁移。"
        action="发起迁移"
        onClick={() => onPhase(1)}
      />
    )
  return (
    <section
      className={`${migration.root} ${styles.reviewPreview}`}
      data-tour-action
      tabIndex={-1}
      aria-label="迁移改动"
    >
      <FileReview
        file={reviewFile}
        diffAvailable
        resultAvailable
        onlyConclusions={false}
        unlinked={[]}
        showUnlinked={false}
        wide={false}
      />
    </section>
  )
}
