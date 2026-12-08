import { useMemo, useState } from 'react'

import ContentState from '@/components/ContentState'

import SourceDirectory, { SourceDirectoryRow } from '../../components/SourceDirectory'
import SourcePathTree from '../../components/SourceDirectory/SourcePathTree'
import type { ReviewFile } from '../patch'

export const UNLINKED = 'unlinked:'

export default function FileTree({
  files,
  expandFolders,
  unlinked,
  selectedPath,
  onSelect
}: {
  files: ReviewFile[]
  expandFolders?: boolean
  unlinked: number
  selectedPath?: string
  onSelect: (path: string) => void
}) {
  const [text, setText] = useState('')
  const [query, setQuery] = useState('')
  const paths = useMemo(
    () => files.map(({ path }) => path).filter((path) => path.toLowerCase().includes(query)),
    [files, query]
  )
  const showUnlinked = unlinked > 0 && '未关联文件的结论'.includes(query)
  return (
    <SourceDirectory
      heading="源码目录"
      compact
      hint={files.length ? `${files.length} 个文件` : '无关联文件'}
      search={{
        value: text,
        onChange: (value) => {
          setText(value)
          if (!value) setQuery('')
        },
        onSearch: (value) => setQuery(value.trim().toLowerCase())
      }}
    >
      {paths.length || showUnlinked ? (
        <SourcePathTree
          key={query}
          paths={paths}
          defaultExpanded={expandFolders}
          flat={Boolean(query)}
          selectedPath={selectedPath}
          onSelect={onSelect}
          extraRow={
            showUnlinked ? (
              <SourceDirectoryRow
                path="未关联文件的结论"
                label={`未关联文件的结论（${unlinked}）`}
                current={selectedPath === UNLINKED}
                onClick={() => onSelect(UNLINKED)}
              />
            ) : null
          }
        />
      ) : (
        <ContentState description={query ? '没有匹配的源码文件' : '暂无可审阅文件'} compact />
      )}
    </SourceDirectory>
  )
}
