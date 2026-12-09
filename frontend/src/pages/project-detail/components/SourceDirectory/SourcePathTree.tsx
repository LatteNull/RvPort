import { type ReactNode, useMemo, useState } from 'react'
import { Button } from 'antd'

import { SourceDirectoryList, SourceDirectoryRow } from '.'

const PAGE_SIZE = 120
type PathNode = { path: string; name: string; children?: PathNode[] }
type Selection = {
  selectedPath?: string
  onSelect: (path: string) => void
  renderFileIndicator?: (path: string) => ReactNode
  fileLabel?: (path: string) => string | undefined
  defaultExpanded?: boolean
}

function compactTree(nodes: PathNode[]): PathNode[] {
  return nodes.map((node) => {
    if (!node.children) return node
    const children = compactTree(node.children)
    const child = children[0]
    return children.length === 1 && child.children
      ? { ...child, name: `${node.name}/${child.name}` }
      : { ...node, children }
  })
}

function toTree(paths: readonly string[]) {
  const root: PathNode[] = []
  const directories = new Map<string, PathNode[]>()
  for (const path of paths) {
    const parts = path.split('/')
    let level = root
    let directory = ''
    for (const name of parts.slice(0, -1)) {
      directory += `${name}/`
      let children = directories.get(directory)
      if (!children) {
        children = []
        directories.set(directory, children)
        level.push({ path: directory, name, children })
      }
      level = children
    }
    level.push({ path, name: parts.at(-1) ?? path })
  }
  return root
}

function DirectoryNode({ node, ...selection }: Selection & { node: PathNode }) {
  const { selectedPath, onSelect, renderFileIndicator, fileLabel, defaultExpanded } = selection
  const [override, setOverride] = useState<{ selectedPath?: string; open: boolean }>()
  const containsSelection = Boolean(selectedPath?.startsWith(node.path))
  const expanded = node.children
    ? override && (!containsSelection || override.selectedPath === selectedPath)
      ? override.open
      : containsSelection || Boolean(defaultExpanded)
    : undefined
  return (
    <SourceDirectoryRow
      path={node.children ? node.path.slice(0, -1) : node.path}
      label={node.name}
      accessibleLabel={node.children ? undefined : fileLabel?.(node.path)}
      expanded={expanded}
      current={node.path === selectedPath}
      trailing={node.children ? undefined : renderFileIndicator?.(node.path)}
      onClick={() => {
        if (node.children) setOverride({ selectedPath, open: !expanded })
        else onSelect(node.path)
      }}
    >
      {expanded && node.children ? <DirectoryRows nodes={node.children} {...selection} /> : null}
    </SourceDirectoryRow>
  )
}

function DirectoryRows({
  nodes,
  extraRow,
  ...selection
}: Selection & { nodes: PathNode[]; extraRow?: ReactNode }) {
  const [limit, setLimit] = useState(PAGE_SIZE)
  const visible = nodes.slice(0, limit)
  const selected = selection.selectedPath
  if (selected && nodes.length > limit) {
    const selectedNode = nodes
      .slice(limit)
      .find((node) => (node.children ? selected.startsWith(node.path) : selected === node.path))
    if (selectedNode) visible.push(selectedNode)
  }
  return (
    <SourceDirectoryList>
      {visible.map((node) => (
        <DirectoryNode key={node.path} node={node} {...selection} />
      ))}
      {nodes.length > limit ? (
        <li>
          <Button type="text" size="small" onClick={() => setLimit((count) => count + PAGE_SIZE)}>
            显示更多文件
          </Button>
        </li>
      ) : null}
      {extraRow}
    </SourceDirectoryList>
  )
}

export default function SourcePathTree({
  paths,
  flat = false,
  compactFolders = false,
  ...props
}: Selection & {
  paths: readonly string[]
  flat?: boolean
  compactFolders?: boolean
  extraRow?: ReactNode
}) {
  const nodes = useMemo(() => {
    if (flat) return paths.map((path) => ({ path, name: path }))
    const tree = toTree(paths)
    return compactFolders ? compactTree(tree) : tree
  }, [flat, compactFolders, paths])
  return <DirectoryRows nodes={nodes} {...props} />
}
