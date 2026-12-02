import { useSyncExternalStore } from 'react'
import { Fragment, Suspense } from 'react'
import { Outlet, useLocation, useNavigate } from 'react-router'
import { ClusterOutlined, MailOutlined, TeamOutlined } from '@ant-design/icons'
import { Tabs } from 'antd'

import ContentState from '@/components/ContentState'
import { getAuthGeneration, subscribeAuthSession } from '@/store/authSession'

import styles from './index.module.scss'

const items = [
  {
    key: '/admin/users',
    label: (
      <Fragment>
        <TeamOutlined /> 用户管理
      </Fragment>
    )
  },
  {
    key: '/admin/mail',
    label: (
      <Fragment>
        <MailOutlined /> 邮箱配置
      </Fragment>
    )
  },
  {
    key: '/admin/workers',
    label: (
      <Fragment>
        <ClusterOutlined /> Worker 管理
      </Fragment>
    )
  }
]

export default function AdminLayout() {
  const generation = useSyncExternalStore(
    subscribeAuthSession,
    getAuthGeneration,
    getAuthGeneration
  )
  const location = useLocation()
  const navigate = useNavigate()

  return (
    <section className={styles.admin}>
      <nav aria-label="管理中心" className={styles.tabs}>
        <Tabs activeKey={location.pathname} items={items} onChange={(key) => void navigate(key)} />
      </nav>
      <div className={styles.body}>
        <Suspense fallback={<ContentState kind="loading" description="正在加载管理页面" compact />}>
          <Outlet key={generation} />
        </Suspense>
      </div>
    </section>
  )
}
