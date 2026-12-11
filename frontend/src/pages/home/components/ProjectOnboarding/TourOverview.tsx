import { ArrowRightOutlined, CheckOutlined } from '@ant-design/icons'
import { Button, Checkbox } from 'antd'

import BaseModal from '@/components/BaseModal'

import { tourSteps } from './model'
import TemperatureExample from './TemperatureExample'

import styles from './overview.module.scss'

interface TourOverviewProps {
  complete: boolean
  hideOnReturn: boolean
  onHideChange: (hide: boolean) => void
  onStart: () => void
  onClose: () => void
}

export default function TourOverview({
  complete,
  hideOnReturn,
  onHideChange,
  onStart,
  onClose
}: TourOverviewProps) {
  const heading = complete ? '最高温仍是 23°C' : 'x86 → RISC-V'
  return (
    <BaseModal
      visible
      width="min(1080px, calc(100% - 32px))"
      title={heading}
      classNames={{ header: styles.dialogTitle }}
      maskClosable={false}
      onCancel={onClose}
      footer={null}
      styles={{
        body: { padding: 0, overflowY: 'auto' },
        container: { padding: 0, maxHeight: 'calc(100dvh - 48px)', overflow: 'auto', borderRadius: 14 }
      }}
    >
      <div className={styles.overview} data-complete={complete}>
        <div className={styles.spread}>
          <div className={styles.lead}>
            <div className={styles.byline}>
              <b>RvPort</b>
              <span aria-hidden>/</span>
              {complete ? (
                <span className={styles.done}><CheckOutlined aria-hidden /> 导览已完成</span>
              ) : '迁移导览'}
            </div>
            <h2 className={complete ? undefined : styles.direction}>
              {complete ? heading : <>x86 <ArrowRightOutlined aria-label="迁移到" /> RISC-V</>}
            </h2>
            <p>
              {complete
                ? '同样的两次读数，迁移前后都选出了下午的 23°C。切换代码，看看 RISC-V 怎样直接取较大值。'
                : '早上 18°C，下午 23°C，哪次测量的温度更高？用这两次读数，看看“取较大值”怎样从 x86 迁到 RISC-V。'}
            </p>
            {complete && (
              <aside className={styles.coldExample} aria-label="零下温度示例">
                <strong>如果两次读数都在零下呢？</strong>
                <span>比较 −2°C 和 −9°C，两种实现都会选出 −2°C。</span>
              </aside>
            )}
          </div>
          <TemperatureExample complete={complete} />
        </div>
        {!complete && (
          <ol className={styles.route} aria-label="迁移流程">
            {tourSteps.map(({ id, title, summary }, index) => (
              <li key={id}>
                <span aria-hidden>{index + 1}</span>
                <strong>{title}</strong>
                <small>{summary}</small>
              </li>
            ))}
          </ol>
        )}
        <div className={styles.footer}>
          <Checkbox checked={hideOnReturn} onChange={(event) => onHideChange(event.target.checked)}>
            不再显示此导览
          </Checkbox>
          <div className={styles.actions}>
            {complete ? (
              <Button type="primary" onClick={onClose}>返回项目列表</Button>
            ) : (
              <>
                <Button type="text" onClick={onClose}>进入项目列表</Button>
                <Button type="primary" onClick={onStart}>开始导览</Button>
              </>
            )}
          </div>
        </div>
      </div>
    </BaseModal>
  )
}
