import StateNotice from '@/components/StateNotice'
import type { ProjectRuntimeEnvironments } from '@/types/project'

import RuntimeEnvironmentCards from '../../components/RuntimeEnvironmentCards'

import styles from '../index.module.scss'

export default function SelectionSummary({
  environments
}: {
  environments: ProjectRuntimeEnvironments
}) {
  const { sourceEnvironment, targetEnvironment } = environments
  if (sourceEnvironment && targetEnvironment) {
    return (
      <section className={styles.runtimeEnvironmentOverview}>
        <h3>当前运行环境</h3>
        <RuntimeEnvironmentCards environments={environments} showConnectionStatus={false} />
      </section>
    )
  }
  const selected = sourceEnvironment ?? targetEnvironment
  const missing = sourceEnvironment ? 'RISC-V 目标环境' : 'x86 源环境'
  return (
    <StateNotice
      startup
      variant="partial"
      title={selected ? `待选择 ${missing}` : '待选择当前运行环境'}
      description="在下方列表中，将连接检查成功的环境设为当前。尚未检查的环境可先执行「环境检查」。"
      details={
        selected
          ? `当前${sourceEnvironment ? '源' : '目标'}环境：${selected.name}（${selected.architecture}）`
          : undefined
      }
    />
  )
}
