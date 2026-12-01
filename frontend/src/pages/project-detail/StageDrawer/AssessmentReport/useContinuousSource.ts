import { useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'

import { getAssessmentSourceContext } from '@/api/project/assessment-review'
import type { AssessmentSourceContext } from '@/types/project/assessment-review'

import { assessmentReviewQueryKeys as keys } from '../../assessmentReviewQueryKeys'
import { assertSourceChunk, joinSourceChunks, SOURCE_CHUNK_SIZE } from './continuousSource'

type Direction = 'before' | 'after'

export function useContinuousSource(reportId: string, anchor?: AssessmentSourceContext) {
  const client = useQueryClient()
  const scope = JSON.stringify([
    reportId,
    anchor?.fileKey,
    anchor?.sourceRevisionId,
    anchor?.contentHash
  ])
  const [loaded, setLoaded] = useState<{
    scope: string
    chunks: ReadonlyMap<number, AssessmentSourceContext>
  }>()
  const [loading, setLoading] = useState<{ scope: string; start: number }>()
  const [failure, setFailure] = useState<{ scope: string; start: number }>()
  const inFlight = useRef<{ scope: string; start: number } | undefined>(undefined)
  const chunks = loaded?.scope === scope ? loaded.chunks : new Map()
  const data = anchor && joinSourceChunks(anchor, chunks)
  const before =
    data?.startLine && data.startLine > 1 ? data.startLine - SOURCE_CHUNK_SIZE : undefined
  const after =
    data?.endLine && data.endLine < (data.totalLines ?? 0) ? data.endLine + 1 : undefined
  const fetchChunk = async (start: number) => {
    if (!anchor) throw new Error('源码尚未加载。')
    const chunk = await client.fetchQuery({
      queryKey: keys.sourceContext(reportId, anchor.fileKey, { startLine: start }),
      queryFn: () => getAssessmentSourceContext(reportId, anchor.fileKey, { startLine: start }),
      staleTime: 60_000
    })
    assertSourceChunk(anchor, chunk, start)
    return chunk
  }
  const load = async (direction: Direction, retry = false) => {
    const start = direction === 'before' ? before : after
    if (
      !start ||
      inFlight.current ||
      (!retry && failure?.scope === scope && failure.start === start)
    )
      return
    const request = { scope, start }
    inFlight.current = request
    setLoading(request)
    setFailure(undefined)
    try {
      const chunk = await fetchChunk(start)
      setLoaded((old) => ({
        scope,
        chunks: new Map([...(old?.scope === scope ? old.chunks : []), [start, chunk]])
      }))
    } catch {
      setFailure(request)
    } finally {
      inFlight.current = undefined
      setLoading(undefined)
    }
  }
  return {
    data,
    before,
    after,
    fetchChunk,
    load,
    loading: loading?.scope === scope,
    failure: failure?.scope === scope ? failure.start : undefined
  }
}
