import { Alert } from 'antd'

import styles from './AnalysisInputNotice.module.scss'

export default function AnalysisInputNotice({ kind }: { kind: 'knowledge-base' | 'specialized' }) {
  const knowledgeBase = kind === 'knowledge-base'

  return (
    <Alert
      className={styles.notice}
      showIcon
      type="info"
      title={knowledgeBase ? 'x86 构建用于增强扫描' : '构建结果可作为增强证据'}
      description={
        <div className={styles.description}>
          <span>
            {knowledgeBase
              ? '导入并设置当前有效源码后即可开始扫描。有匹配的编译数据库时，服务端会自动使用它增强分析。'
              : '这项分析以当前源码为基础；构建结果可提供额外证据，帮助提高判断准确性。当前能否启动以下方前置检查为准。'}
          </span>
        </div>
      }
    />
  )
}
