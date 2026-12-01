import { type ReactNode, useEffect, useRef, useState } from 'react'
import { ArrowRightOutlined, SearchOutlined } from '@ant-design/icons'
import { Button, Input, Space } from 'antd'

import type { AssessmentSourceContext } from '@/types/project/assessment-review'

import { SOURCE_CHUNK_SIZE } from '../continuousSource'

import styles from './AssessmentReviewBrowser.module.scss'

export default function SourceNavigation({
  data,
  disabled,
  fetchChunk,
  getPosition,
  rangeControls,
  jump
}: {
  data: AssessmentSourceContext
  disabled: boolean
  fetchChunk: (start: number) => Promise<AssessmentSourceContext>
  getPosition: () => number
  rangeControls?: ReactNode
  jump: (line: number) => void
}) {
  const [line, setLine] = useState('')
  const [lineError, setLineError] = useState(false)
  const [previous, setPrevious] = useState<number>()
  const [search, setSearch] = useState<{ matches: number[]; truncated: boolean }>()
  const [searchProgress, setSearchProgress] = useState<number>()
  const searching = searchProgress !== undefined
  const [searchError, setSearchError] = useState(false)
  const request = useRef(0)
  useEffect(
    () => () => {
      request.current += 1
    },
    []
  )

  const go = (target: number) => {
    setPrevious(getPosition())
    jump(target)
  }
  const find = async (value: string) => {
    const needle = value.trim().toLowerCase()
    if (!needle) {
      request.current += 1
      setSearch(undefined)
      setSearchError(false)
      setSearchProgress(undefined)
      return
    }
    const id = ++request.current
    setSearchProgress(0)
    setSearchError(false)
    setSearch(undefined)
    const matches: number[] = []
    const total = data.totalLines ?? 0
    try {
      for (let start = 1; start <= total; start += SOURCE_CHUNK_SIZE) {
        const end = Math.min(start + SOURCE_CHUNK_SIZE - 1, total)
        const lines =
          data.startLine !== undefined && (data.endLine ?? 0) >= end && data.startLine <= start
            ? data.lines.slice(start - data.startLine, end - data.startLine + 1)
            : (await fetchChunk(start)).lines
        if (request.current !== id) return
        setSearchProgress(end)
        for (const { lineNumber, text } of lines) {
          if (text.toLowerCase().includes(needle)) matches.push(lineNumber)
          if (matches.length > 100) break
        }
        if (matches.length > 100) break
      }
      setSearch({ matches: matches.slice(0, 100), truncated: matches.length > 100 })
    } catch {
      if (request.current === id) setSearchError(true)
    } finally {
      if (request.current === id) setSearchProgress(undefined)
    }
  }
  return (
    <div className={styles.sourceNavigation} aria-label="源码导航">
      <div className={styles.sourceTools}>
        <Input.Search
          size="small"
          className={styles.sourceSearch}
          aria-label="查找文件内容"
          placeholder="查找源码"
          maxLength={256}
          disabled={disabled}
          loading={searching}
          allowClear
          enterButton={
            <Button
              aria-label="搜索源码"
              disabled={disabled}
              icon={<SearchOutlined aria-hidden />}
              loading={searching}
            />
          }
          onChange={(event) => {
            if (!event.target.value) void find('')
          }}
          onSearch={(value) => void find(value)}
        />
        <form
          className={styles.sourceJump}
          onSubmit={(event) => {
            event.preventDefault()
            const target = Number(line.trim())
            if (
              !/^\d+$/.test(line.trim()) ||
              !Number.isSafeInteger(target) ||
              target < 1 ||
              target > (data.totalLines ?? 0)
            ) {
              setLineError(true)
              return
            }
            setLineError(false)
            go(target)
          }}
        >
          <Space.Compact size="small">
            <Input
              aria-label="目标行号"
              placeholder="行号"
              disabled={disabled}
              inputMode="numeric"
              value={line}
              aria-invalid={lineError}
              status={lineError ? 'error' : undefined}
              onChange={(event) => {
                setLine(event.target.value)
                setLineError(false)
              }}
            />
            <Button
              aria-label="跳转"
              title="跳转到指定行"
              disabled={disabled}
              htmlType="submit"
              icon={<ArrowRightOutlined aria-hidden />}
            />
          </Space.Compact>
        </form>
        {previous !== undefined ? (
          <Button
            size="small"
            type="text"
            onClick={() => {
              jump(previous)
              setPrevious(undefined)
            }}
          >
            返回原位置
          </Button>
        ) : null}
        {rangeControls}
      </div>
      {searching ? (
        <Space>
          <span role="status">
            正在查找，已检查 {searchProgress} / {data.totalLines} 行
          </span>
          <Button type="link" size="small" onClick={() => void find('')}>
            停止查找
          </Button>
        </Space>
      ) : null}
      {lineError ? <div role="alert">请输入 1–{data.totalLines} 的行号。</div> : null}
      {searchError ? <div role="alert">文件查找失败，请重试。</div> : null}
      {search ? (
        <div className={styles.sourceSearchResults}>
          <span role="status">
            {search.truncated ? '显示前 100 个匹配行' : `找到 ${search.matches.length} 个匹配行`}
          </span>
          {search.matches.map((match) => (
            <Button key={match} size="small" type="link" onClick={() => go(match)}>
              第 {match} 行
            </Button>
          ))}
        </div>
      ) : null}
    </div>
  )
}
