import { useState } from 'react'
import { HistoryOutlined } from '@ant-design/icons'
import { Alert, Button, Flex, Input, Radio, Select } from 'antd'
import { isAxiosError } from 'axios'

import BaseModal from '@/components/BaseModal'
import type { AiMigrationRollbackRequest, AiMigrationRun } from '@/types/project/ai-migration'
import { formatDateTime } from '@/utils/display'

import { isActiveMigration } from '../runs'
import { useMigrationHistory } from '../useMigrationHistory'

import styles from '../index.module.scss'

const rollbackModes = [
  {
    value: 'hard',
    label: '恢复所选提交',
    description: '恢复所选提交的源码，并丢弃工作区中的未提交修改。'
  },
  {
    value: 'commit',
    label: '保留工作区并回退提交',
    description: '将提交位置回退到所选版本，保留当前工作区内容。'
  },
  {
    value: 'working-tree',
    label: '丢弃未提交修改',
    description: '清除工作区中的未提交修改，恢复到当前提交。'
  }
] as const

export default function RunHistory({
  projectId,
  run,
  initialPath
}: {
  projectId: string
  run: AiMigrationRun
  initialPath?: string
}) {
  const [pathOverride, setPath] = useState<string>()
  const [dialog, setDialog] = useState<'source' | 'rollback'>()
  const [target, setTarget] = useState<AiMigrationRollbackRequest['target']>()
  const path = pathOverride ?? initialPath ?? ''
  const model = useMigrationHistory(projectId, run, dialog === 'source' ? path : '')
  const { entry, history, rollback } = model
  const active = isActiveMigration(run.status)
  const preparing = active && isAxiosError(history.error) && history.error.response?.status === 409
  const locked = active || rollback.isPending || history.isFetching || history.isError || !entry
  const canConfirm = !locked && Boolean(target) && (target === 'working-tree' || !entry?.current)
  const historyMessage = history.isPending
    ? '正在读取版本历史'
    : preparing
      ? '版本历史将在迁移工作区就绪后显示'
      : history.isError
        ? '版本历史不可用，旧运行可能未保留 Git 仓库。'
        : '此运行暂无版本记录'

  const confirmRollback = () => {
    if (!canConfirm || !target || !entry) return
    rollback.mutate(
      { target, ...(target === 'working-tree' ? {} : { commitHash: entry.hash }) },
      { onSuccess: () => setDialog(undefined) }
    )
  }

  return (
    <section className={styles.history} aria-label="运行版本历史">
      <div className={styles.historyToolbar}>
        <h3>
          <HistoryOutlined aria-hidden />
          版本历史
        </h3>
        {entry ? (
          <>
            <Select
              className={styles.historySelect}
              size="small"
              aria-label="历史提交"
              value={entry.hash}
              onChange={model.select}
              disabled={rollback.isPending}
              options={history.data?.map((item) => ({
                value: item.hash,
                label: `${item.shortHash} · ${item.structured ? item.label : item.message}${item.current ? ' · 当前版本' : ''}`
              }))}
            />
            <span className={styles.historyTime} title={entry.hash}>
              {formatDateTime(entry.time)}
            </span>
            <div className={styles.historyActions}>
              {entry.current ? null : (
                <Button type="text" size="small" onClick={() => setDialog('source')}>
                  查看该版本文件
                </Button>
              )}
              {active ? null : (
                <Button
                  type="text"
                  size="small"
                  disabled={locked}
                  onClick={() => {
                    setTarget(entry.current ? undefined : 'hard')
                    setDialog('rollback')
                  }}
                >
                  回滚版本
                </Button>
              )}
            </div>
          </>
        ) : (
          <>
            <p className={styles.historyTime} role="status">
              {historyMessage}
            </p>
            {history.isError && !preparing ? (
              <Button type="text" size="small" onClick={() => void history.refetch()}>
                重新读取历史
              </Button>
            ) : null}
          </>
        )}
      </div>
      {model.rolledBack ? (
        <Alert type="success" title="回滚请求已完成，版本与产物已重新读取。" showIcon />
      ) : null}
      <BaseModal
        visible={dialog === 'source' && entry?.current === false}
        title="查看历史版本文件"
        width={800}
        footer={null}
        onCancel={() => setDialog(undefined)}
      >
        <Flex vertical gap={12}>
          {entry ? (
            <code title={entry.hash}>
              {entry.shortHash} · {formatDateTime(entry.time)}
            </code>
          ) : null}
          <label>
            源码相对路径
            <Input
              value={path}
              placeholder="例如 src/main.c"
              onChange={(event) => setPath(event.target.value)}
            />
          </label>
          {path && !model.safePath ? (
            <p role="alert">请输入源码内的相对路径。</p>
          ) : model.file.isFetching ? (
            <p role="status">正在读取历史源码…</p>
          ) : model.file.isError ? (
            <p role="alert">此版本的文件不可用，请核对文件路径和提交。</p>
          ) : model.file.isSuccess ? (
            <pre className={styles.historySource} aria-label="历史源码">
              {model.file.data || '（空文件）'}
            </pre>
          ) : null}
        </Flex>
      </BaseModal>
      <BaseModal
        visible={dialog === 'rollback'}
        title="确认回滚迁移版本"
        busy={rollback.isPending}
        onCancel={() => setDialog(undefined)}
        footer={
          <Flex gap={8}>
            <Button disabled={rollback.isPending} onClick={() => setDialog(undefined)}>
              取消
            </Button>
            <Button
              danger
              type="primary"
              disabled={!canConfirm}
              loading={rollback.isPending}
              onClick={confirmRollback}
            >
              确认回滚
            </Button>
          </Flex>
        }
      >
        <Flex vertical gap={12}>
          {entry ? (
            <div>
              所选提交：<code>{entry.shortHash}</code>
            </div>
          ) : null}
          <Radio.Group
            aria-label="回滚方式"
            value={target}
            onChange={(event) => setTarget(event.target.value)}
          >
            <Flex vertical gap={8}>
              {rollbackModes.map((mode) => (
                <Radio
                  key={mode.value}
                  value={mode.value}
                  disabled={rollback.isPending || (entry?.current && mode.value !== 'working-tree')}
                >
                  {mode.label}
                </Radio>
              ))}
            </Flex>
          </Radio.Group>
          {target ? (
            <div>{rollbackModes.find((mode) => mode.value === target)?.description}</div>
          ) : null}
          {model.error ? <Alert type="error" title={model.error} showIcon /> : null}
        </Flex>
      </BaseModal>
    </section>
  )
}
