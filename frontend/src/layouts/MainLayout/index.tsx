import { useSyncExternalStore } from 'react'
import { Suspense } from 'react'
import { Link, Outlet, useNavigate } from 'react-router'
import {
  ApiOutlined,
  AppstoreOutlined,
  DownOutlined,
  LogoutOutlined,
  SettingOutlined,
  UserOutlined
} from '@ant-design/icons'
import type { MenuProps } from 'antd'
import { Avatar, Button, Dropdown, Layout } from 'antd'

import { logout as logoutApi } from '@/api/auth'
import logo from '@/assets/images/logo.svg'
import ContentState from '@/components/ContentState'
import { useSubmissionSession } from '@/hooks/useSubmissionSession'
import { getAuthGeneration, subscribeAuthSession } from '@/store/authSession'
import { useAuthStore } from '@/store/authStore'
import { feedback } from '@/utils/feedback'

import styles from './index.module.scss'

const { Header, Content } = Layout

export default function MainLayout() {
  const generation = useSyncExternalStore(
    subscribeAuthSession,
    getAuthGeneration,
    getAuthGeneration
  )
  const navigate = useNavigate()
  const logout = useAuthStore((s) => s.logout)
  const user = useAuthStore((s) => s.user)
  const session = useSubmissionSession(user?.id ?? 'logout')
  const loggingOut = session.busy
  const handleLogout = async () => {
    await session.run(async (isCurrent) => {
      try {
        const { loggedOut } = await logoutApi()
        if (!isCurrent()) return
        if (!loggedOut) {
          feedback.error('退出登录失败，请重试')
          return
        }
        logout()
        feedback.success('已退出登录')
        void navigate('/login', { replace: true })
      } catch {
        /* 请求层负责当前会话错误反馈。 */
      }
    })
  }

  if (!user) return <ContentState kind="loading" description="正在切换页面" compact />

  const menuItems: MenuProps['items'] = [
    {
      key: 'profile',
      icon: <SettingOutlined />,
      label: '个人设置'
    },
    {
      key: 'models',
      icon: <ApiOutlined />,
      label: '模型配置'
    },
    ...(user?.isSuperAdmin
      ? [
          {
            key: 'admin',
            icon: <AppstoreOutlined />,
            label: '管理中心'
          }
        ]
      : []),
    { type: 'divider' },
    {
      key: 'logout',
      danger: true,
      icon: <LogoutOutlined />,
      label: '退出登录'
    }
  ]
  const handleMenuClick: MenuProps['onClick'] = ({ key }) => {
    if (key === 'profile') navigate('/settings/profile')
    if (key === 'models') navigate('/settings/models')
    if (key === 'admin') navigate('/admin/users')
    if (key === 'logout') void handleLogout()
  }
  const userName = user?.displayName || user?.username || '当前用户'

  return (
    <Layout className={styles.root}>
      <a className={styles.skipLink} href="#main-content">
        跳至主内容
      </a>
      <Header className={styles.header}>
        <div className={styles.headerInner} data-layout-width="workspace">
          <Link aria-label="RvPort，返回项目列表" className={styles.logoLink} to="/home">
            <img src={logo} alt="" className={styles.logo} height={33} width={121} />
          </Link>
          <Dropdown menu={{ items: menuItems, onClick: handleMenuClick }} trigger={['click']}>
            <Button
              aria-label="账户菜单"
              className={styles.userMenuButton}
              disabled={loggingOut}
              type="text"
            >
              <Avatar className={styles.userAvatar} icon={<UserOutlined />} size={28} />
              <span className={styles.userName}>{userName}</span>
              <DownOutlined className={styles.userMenuArrow} />
            </Button>
          </Dropdown>
        </div>
      </Header>
      <Content className={styles.content} id="main-content" tabIndex={-1}>
        <div className={styles.contentInner} data-layout-width="workspace">
          <Suspense fallback={<ContentState kind="loading" description="正在加载页面" compact />}>
            <Outlet key={generation} />
          </Suspense>
        </div>
      </Content>
    </Layout>
  )
}
