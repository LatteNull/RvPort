import { useState } from 'react'
import { Button, Pagination, Tag } from 'antd'

import ContentState from '@/components/ContentState'
import type { AssessmentSourceNode } from '@/types/project/assessment-review'

import SourceDirectory, {
  SourceDirectoryList,
  SourceDirectoryRow
} from '../../../components/SourceDirectory'
import {
  type ReviewLocation,
  reviewStateColors,
  reviewStateLabels,
  sourceReviewStatus
} from '../reviewPresentation'
import { useAssessmentSourceTree } from '../useAssessmentReviewBrowser'

import browserStyles from './AssessmentReviewBrowser.module.scss'
import styles from './AssessmentWorkspace.module.scss'

type TreeProps = {
  reportId: string
  active?: boolean
  selectedFile?: string
  selectedPath?: string
  select: (file: ReviewLocation) => void
}

function SourceNode({
  node,
  search,
  ...props
}: TreeProps & { node: AssessmentSourceNode; search?: boolean }) {
  const [opened, setOpened] = useState<boolean>()
  const directory = node.kind === 'DIRECTORY'
  const status = sourceReviewStatus(node)
  const expanded = opened ?? Boolean(props.selectedPath?.startsWith(`${node.path}/`))
  return (
    <SourceDirectoryRow
      path={node.path}
      label={search ? node.path : node.name}
      expanded={directory ? expanded : undefined}
      current={node.fileKey === props.selectedFile}
      reviewState={status?.state}
      onClick={() =>
        directory
          ? setOpened(!expanded)
          : props.select({ fileKey: node.fileKey, path: node.path, line: 1 })
      }
      trailing={
        status ? (
          <Tag
            color={reviewStateColors[status.state]}
            title={`${reviewStateLabels[status.state]} ${status.count} 项`}
            aria-label={`${reviewStateLabels[status.state]} ${status.count} 项`}
          >
            {status.count} 项
          </Tag>
        ) : !directory && !node.contextAvailable ? (
          <small>不可读</small>
        ) : null
      }
    >
      {directory && expanded ? <SourceChildren {...props} parentKey={node.fileKey} /> : null}
    </SourceDirectoryRow>
  )
}

function SourceChildren({ parentKey, ...props }: TreeProps & { parentKey: string }) {
  const tree = useAssessmentSourceTree(props.reportId, props.active, parentKey)
  return <SourceNodes {...props} tree={tree} />
}

function SourceNodes({
  tree,
  ...props
}: TreeProps & { tree: ReturnType<typeof useAssessmentSourceTree> }) {
  return (
    <>
      {tree.query.isPending ? (
        <ContentState compact kind="loading" description="正在读取源码目录" />
      ) : tree.query.isError ? (
        <ContentState compact kind="error" description="源码目录加载失败">
          <Button onClick={() => void tree.query.refetch()}>重试目录</Button>
        </ContentState>
      ) : tree.query.data?.items.length ? (
        <SourceDirectoryList>
          {tree.query.data.items.map((node) => (
            <SourceNode key={node.fileKey} {...props} node={node} search={Boolean(tree.keyword)} />
          ))}
        </SourceDirectoryList>
      ) : (
        <p className={styles.noFiles}>
          {tree.keyword ? '没有匹配的源码文件' : '此目录没有已知源码'}
        </p>
      )}
      {(tree.query.data?.total ?? 0) > 50 ? (
        <Pagination
          simple
          size="small"
          current={tree.page}
          pageSize={50}
          total={tree.query.data?.total}
          onChange={tree.changePage}
        />
      ) : null}
    </>
  )
}

export default function ReviewSourceTree(props: TreeProps) {
  const tree = useAssessmentSourceTree(props.reportId, props.active)
  const [text, setText] = useState('')
  return (
    <div className={styles.tree}>
      <SourceDirectory
        heading="源码目录"
        hint="包含零发现文件"
        search={{
          value: text,
          onChange: (value) => {
            setText(value)
            if (!value) tree.search('')
          },
          onSearch: tree.search
        }}
      >
        {tree.keyword ? <p className={browserStyles.treePath}>路径搜索结果</p> : null}
        <SourceNodes {...props} tree={tree} />
      </SourceDirectory>
    </div>
  )
}
