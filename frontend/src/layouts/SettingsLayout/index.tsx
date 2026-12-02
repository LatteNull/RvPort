import { Outlet, useLocation, useNavigate } from 'react-router'
import { Tabs } from 'antd'

import styles from './index.module.scss'

const items = [
  { key: '/settings/profile', label: '账户资料' },
  { key: '/settings/models', label: '模型配置' }
]

export default function SettingsLayout() {
  const location = useLocation()
  const navigate = useNavigate()

  return (
    <section className={styles.settings}>
      <nav aria-label="个人设置" className={styles.tabs}>
        <Tabs activeKey={location.pathname} items={items} onChange={(key) => void navigate(key)} />
      </nav>
      <div className={styles.body}>
        <Outlet />
      </div>
    </section>
  )
}
