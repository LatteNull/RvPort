import { type CSSProperties, lazy, type ReactNode, Suspense, useContext } from 'react'
import { Button, Flex } from 'antd'

import BaseDrawer, { type BaseDrawerProps } from '@/components/BaseDrawer'
import TableViewStateProvider from '@/components/BaseTable/TableViewStateProvider'

import { StageDrawerWidthContext } from '../drawerWidth'
import RecordViewTitle from './RecordViewTitle'
import StagePanel from './StagePanel'
import { StagePresentationContext } from './StagePresentationContext'
import StageRefreshButton, { type StageRefreshAction } from './StageRefreshButton'
import { ExecutionLogNavigation, useExecutionLogView } from './useExecutionLogView'

import layoutStyles from './StageSurface.module.scss'

const ExecutionLogDetail = lazy(() => import('./ExecutionLogDetail'))

export default function StageSurface({
  afterOpenChange,
  children,
  formColumn = false,
  extra,
  executionLogs = false,
  footer,
  onHistory,
  historyLabel = '查看历史记录',
  refresh,
  loading,
  panelScrollKey,
  panelTitleVisible = false,
  listStateScope = 'owned',
  styles,
  title,
  visible,
  ...drawerProps
}: BaseDrawerProps & {
  children?: ReactNode
  executionLogs?: boolean
  formColumn?: boolean
  listStateScope?: 'owned' | 'external'
  panelTitleVisible?: boolean
  panelScrollKey?: string
  onHistory?: () => void
  historyLabel?: string
  refresh?: StageRefreshAction
}) {
  const presentation = useContext(StagePresentationContext)
  const { log, navigation, back } = useExecutionLogView(Boolean(visible))
  const detail = executionLogs && visible ? log : null
  const logTitle = detail?.diagnostic ? '诊断日志' : '原始日志'
  const surfaceTitle = detail ? (
    <RecordViewTitle autoFocus backLabel="返回执行概览" title={logTitle} onBack={back} />
  ) : (
    title
  )
  const overview =
    formColumn && presentation !== 'panel' ? (
      <div className={layoutStyles.formColumn}>{children}</div>
    ) : (
      children
    )
  const content = executionLogs ? (
    <ExecutionLogNavigation.Provider value={navigation}>
      <div className={layoutStyles.logOrigin} hidden={Boolean(detail)}>
        {overview}
      </div>
      {detail && (
        <section aria-label={logTitle} className={layoutStyles.logDetail}>
          <Suspense fallback={<p role="status">正在打开执行日志…</p>}>
            <ExecutionLogDetail key={detail.taskId} {...detail} />
          </Suspense>
        </section>
      )}
    </ExecutionLogNavigation.Provider>
  ) : (
    overview
  )
  const actions =
    onHistory || refresh ? (
      <Flex align="center" gap={4}>
        {onHistory ? (
          <Button type="link" onClick={onHistory}>
            {historyLabel}
          </Button>
        ) : null}
        {extra}
        {refresh ? <StageRefreshButton {...refresh} /> : null}
      </Flex>
    ) : (
      extra
    )
  const width = useContext(StageDrawerWidthContext)
  // Complete detail content scrolls here; code/log viewers own their bounded inner viewport.
  const bodyStyle: CSSProperties = {
    flex: 1,
    maxWidth: '100%',
    minWidth: 0,
    minHeight: 0,
    padding: presentation === 'panel' ? '8px 12px' : '16px 24px',
    overscrollBehavior: 'contain',
    overflowX: 'hidden',
    overflowY: 'auto'
  }
  const resolvedStyles = typeof styles === 'function' ? undefined : styles
  const resolveSurfaceStyles = (slots: typeof resolvedStyles) => ({
    ...slots,
    body: {
      ...bodyStyle,
      ...slots?.body,
      ...(detail
        ? ({
            display: 'flex',
            flexDirection: 'column',
            overflowY: 'hidden'
          } satisfies CSSProperties)
        : {})
    },
    // Keep the drawer's slide animation without animating layout during a viewport resize.
    wrapper: { transitionProperty: 'transform', ...slots?.wrapper }
  })
  const surfaceStyles = resolveSurfaceStyles(resolvedStyles)

  const wrap = (content: ReactNode) =>
    listStateScope === 'external' ? (
      content
    ) : (
      <TableViewStateProvider active={visible}>{content}</TableViewStateProvider>
    )
  if (presentation === 'panel') {
    return wrap(
      <StagePanel
        extra={!detail && (panelTitleVisible || onHistory || refresh) ? actions : undefined}
        footer={detail ? undefined : footer}
        loading={!detail && Boolean(loading)}
        scrollKey={panelScrollKey}
        showTitle={Boolean(detail) || panelTitleVisible}
        styles={surfaceStyles}
        title={surfaceTitle}
        visible={visible}
        onVisibleChange={afterOpenChange}
      >
        {content}
      </StagePanel>
    )
  }

  return wrap(
    <BaseDrawer
      {...drawerProps}
      size={drawerProps.size ?? width}
      afterOpenChange={afterOpenChange}
      extra={detail ? undefined : actions}
      footer={
        detail ? undefined : formColumn && footer != null ? (
          <div className={`${layoutStyles.formColumn} ${layoutStyles.formFooter}`}>{footer}</div>
        ) : (
          footer
        )
      }
      loading={!detail && loading}
      styles={
        typeof styles === 'function' ? (info) => resolveSurfaceStyles(styles(info)) : surfaceStyles
      }
      title={surfaceTitle}
      visible={visible}
    >
      {content}
    </BaseDrawer>
  )
}
