import { describe, expect, it } from 'vitest'

import {
  buildIssueBackgroundDecorations,
  buildIssueDecorations,
  buildIssueGlyphDecorations,
  buildSelectedIssueDecoration,
  type SourceIssue
} from './assessmentSourceDecorations'

const issues: SourceIssue[] = [
  {
    id: 'header',
    line: 2,
    sourceZh: '引用了 x86 专用头文件。',
    status: 'included',
    titleZh: 'SSE 头文件引用'
  },
  {
    id: 'device',
    line: 10,
    sourceZh: '设备接口不兼容。',
    status: 'review',
    titleZh: '设备调用待复核'
  },
  {
    id: 'another-device',
    line: 10,
    sourceZh: '同一行重复发现。',
    status: 'excluded',
    titleZh: '重复设备发现'
  }
]

describe('assessment source issue decorations', () => {
  it('keeps all line backgrounds independent of selection and uses status priority for overlaps', () => {
    const backgrounds = buildIssueBackgroundDecorations(
      [
        ...issues.slice(1),
        { ...issues[0], line: 10 },
        { ...issues[0], line: 12, status: 'excluded' }
      ],
      20
    )
    expect(backgrounds).toHaveLength(2)
    expect(backgrounds.map((value) => value.options)).toEqual([
      {
        isWholeLine: true,
        className: 'assessmentIssueLine assessmentIssueLine-included',
        zIndex: 1
      },
      {
        isWholeLine: true,
        className: 'assessmentIssueLine assessmentIssueLine-excluded',
        zIndex: 1
      }
    ])
    expect(buildSelectedIssueDecoration(10, 'review', 20)[0].options.zIndex).toBe(2)
  })
  it('limits persistent backgrounds to the displayed source segment', () => {
    expect(buildIssueBackgroundDecorations(issues, 0)).toEqual([])
    expect(buildIssueBackgroundDecorations(issues, 500, 501)).toEqual([])
    const background = buildIssueBackgroundDecorations([{ ...issues[0], line: 1100 }], 201, 1001)[0]
    expect(background.range.startLineNumber).toBe(100)
    expect(background.options.glyphMarginClassName).toBeUndefined()
  })

  it('uses one non-whole-line glyph per source line so wrapped text cannot duplicate circles', () => {
    const glyphs = buildIssueGlyphDecorations(issues, 20)
    expect(glyphs).toHaveLength(2)
    expect(glyphs[1].options.glyphMarginClassName).toContain('review')
    expect(
      glyphs.every(
        (glyph) =>
          glyph.options.isWholeLine === false &&
          glyph.range.startColumn === glyph.range.endColumn &&
          !glyph.options.className
      )
    ).toBe(true)
    expect(glyphs[1].options.glyphMarginHoverMessage).toEqual(
      expect.objectContaining({ value: expect.stringContaining('重复设备发现') })
    )
    expect(
      buildIssueGlyphDecorations([{ ...issues[0], line: 1100 }], 201, 1001)[0].range.startLineNumber
    ).toBe(100)
    expect(buildIssueGlyphDecorations(issues, 0)).toEqual([])
  })
  it('prioritizes to-fix glyph color when one line contains multiple states', () => {
    const glyph = buildIssueGlyphDecorations(
      [{ ...issues[0], line: 10 }, ...issues.slice(1)],
      20
    )[0]
    expect(glyph.options.glyphMarginClassName).toContain('included')
  })
  it('does not create selected-line backgrounds outside the displayed source segment', () => {
    expect(buildSelectedIssueDecoration(undefined, 'review', 500, 501)).toEqual([])
    expect(buildSelectedIssueDecoration(501, undefined, 500, 501)).toEqual([])
    for (const line of [500, 1001, 501.5])
      expect(buildSelectedIssueDecoration(line, 'review', 500, 501)).toEqual([])
    expect(buildSelectedIssueDecoration(1000, 'review', 500, 501)[0].range.startLineNumber).toBe(
      500
    )
    expect(buildSelectedIssueDecoration(501, 'review', 0, 501)).toEqual([])
  })
  it('marks issue lines and highlights the selected issue', () => {
    const decorations = buildIssueDecorations(issues, 'device', 20)

    const glyphs = decorations.filter((decoration) => decoration.options.glyphMarginClassName)
    const backgrounds = decorations.filter((decoration) => decoration.options.className)
    expect(glyphs).toHaveLength(2)
    expect(backgrounds).toHaveLength(2)
    expect(glyphs[0].range.startLineNumber).toBe(2)
    expect(glyphs[0].options.glyphMarginClassName).toContain('included')
    expect(glyphs[1].range.startLineNumber).toBe(10)
    expect(glyphs[1].options.glyphMarginClassName).toContain('active')
    expect(glyphs[1].options.glyphMarginHoverMessage).toEqual({
      value:
        '**第 10 行 · 设备调用待复核**\n\n设备接口不兼容。\n\n---\n\n**第 10 行 · 重复设备发现**\n\n同一行重复发现。'
    })
  })

  it('ignores issue locations outside the source file', () => {
    const decorations = buildIssueDecorations(
      [
        { id: 'zero', line: 0, sourceZh: '', status: 'included', titleZh: '无效行' },
        { id: 'fraction', line: 1.5, sourceZh: '', status: 'review', titleZh: '非整数行' },
        { id: 'past-end', line: 21, sourceZh: '', status: 'excluded', titleZh: '超出文件' },
        issues[0]
      ],
      undefined,
      20
    )

    expect(decorations).toHaveLength(1)
    expect(decorations[0].range.startLineNumber).toBe(2)
    expect(buildIssueDecorations(issues, undefined, 0)).toEqual([])
  })
})
