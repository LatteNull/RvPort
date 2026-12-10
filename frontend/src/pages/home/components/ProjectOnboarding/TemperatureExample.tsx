import { useLayoutEffect, useRef, useState } from 'react'
import { FileTextOutlined } from '@ant-design/icons'

import { example, listings } from './fixture'

import styles from './overview.module.scss'

type Version = keyof typeof listings
const visibleHighlight = '[data-visible="true"] mark i'

function Listing({ version, visible }: { version: Version; visible: boolean }) {
  const listing = listings[version]
  return (
    <div
      className={styles.listing}
      data-visible={visible}
      data-version={version}
      aria-hidden={!visible}
    >
      <div className={styles.archLabel}>{listing.label}</div>
      <div className={styles.snippet}>
        {listing.lines.map((text, index) => {
          const line = listing.startLine + index
          const offset = text.indexOf(listing.instruction)
          return (
            <div className={styles.sourceRow} key={line}>
              <span aria-hidden>{line}</span>
              <code>
                {line === example.line ? (
                  <>
                    {text.slice(0, offset)}
                    <mark><i aria-hidden />{listing.instruction}</mark>
                    {text.slice(offset + listing.instruction.length)}
                  </>
                ) : text}
              </code>
            </div>
          )
        })}
      </div>
      <p className={styles.annotation}>{listing.explanation}</p>
    </div>
  )
}

export default function TemperatureExample({ complete }: { complete: boolean }) {
  const [version, setVersion] = useState<Version>(complete ? 'riscv' : 'x86')
  const panel = useRef<HTMLDivElement>(null)
  const origin = useRef<{ rect: DOMRect; color: string } | null>(null)

  function select(next: Version) {
    if (next === version) return
    // 连续切换也从当前可见高亮的位置出发。
    const highlight = panel.current?.querySelector(visibleHighlight)
    if (highlight) {
      origin.current = {
        rect: highlight.getBoundingClientRect(),
        color: getComputedStyle(highlight).backgroundColor
      }
    }
    setVersion(next)
  }

  useLayoutEffect(() => {
    const from = origin.current
    origin.current = null
    const next = panel.current?.querySelector(visibleHighlight)
    if (!from || !next?.animate || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      return
    }
    const to = next.getBoundingClientRect()
    if (!to.width || !to.height) return
    const translate = `translate(${from.rect.x - to.x}px, ${from.rect.y - to.y}px)`
    const scale = `scale(${from.rect.width / to.width}, ${from.rect.height / to.height})`
    const animation = next.animate(
      [
        { transform: `${translate} ${scale}`, backgroundColor: from.color },
        { transform: 'none', backgroundColor: getComputedStyle(next).backgroundColor }
      ],
      { duration: 200, easing: 'cubic-bezier(.2,.7,.25,1)' }
    )
    return () => animation.cancel()
  }, [version])

  return (
    <figure className={styles.sheet}>
      <figcaption>
        <FileTextOutlined aria-hidden /> <code>{example.file}</code>
      </figcaption>
      <div className={styles.readings}>
        <span>早上 <b>18°C</b></span>
        <span>下午 <b>23°C</b></span>
        <span>最高 <b>23°C</b></span>
      </div>
      <div className={styles.revisions} ref={panel}>
        <Listing version="x86" visible={version === 'x86'} />
        {complete && <Listing version="riscv" visible={version === 'riscv'} />}
      </div>
      {complete && (
        <div role="group" aria-label="示例源码对照" className={styles.switcher}>
          <button type="button" aria-pressed={version === 'x86'} onClick={() => select('x86')}>
            迁移前 · x86
          </button>
          <button type="button" aria-pressed={version === 'riscv'} onClick={() => select('riscv')}>
            迁移后 · RISC-V
          </button>
        </div>
      )}
    </figure>
  )
}
