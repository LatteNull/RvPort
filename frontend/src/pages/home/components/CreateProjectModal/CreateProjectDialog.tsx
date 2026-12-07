import { type Ref, useEffect } from 'react'
import { Button, Form, type FormInstance, Input, Select } from 'antd'

import BaseModal from '@/components/BaseModal'
import { projectArchitectureConfig } from '@/config/project-status'
import type { CreateProjectRequest } from '@/types/project'

import styles from './index.module.scss'

const defaultValues: CreateProjectRequest = {
  name: '',
  description: '',
  sourceArch: 'x86_64',
  targetArch: 'riscv64'
}

const sourceArchOptions = [projectArchitectureConfig.x86_64]
const targetArchOptions = [projectArchitectureConfig.riscv64]

interface CreateProjectDialogProps {
  visible: boolean
  isPending?: boolean
  form: FormInstance<CreateProjectRequest>
  initialValues?: CreateProjectRequest
  importButtonRef?: Ref<HTMLButtonElement>
  afterOpenChange?: (open: boolean) => void
  onCancel: () => void
  primaryLabel: string
  onPrimary: () => void
  onOpenWorkbench: () => void
}

export default function CreateProjectDialog({
  visible,
  isPending = false,
  form,
  initialValues = defaultValues,
  importButtonRef,
  afterOpenChange,
  onCancel,
  primaryLabel,
  onPrimary,
  onOpenWorkbench
}: CreateProjectDialogProps) {
  useEffect(() => {
    if (visible) form.setFieldsValue(initialValues)
  }, [form, initialValues, visible])

  const footer = (
    <div className={styles.modalFooter}>
      <Button className={styles.modalFooterButton} disabled={isPending} onClick={onCancel}>
        取消
      </Button>
      <Button
        className={styles.modalFooterButton}
        type="default"
        loading={isPending}
        onClick={onOpenWorkbench}
      >
        创建并进入工作台
      </Button>
      <Button
        className={styles.modalFooterButton}
        ref={importButtonRef}
        type="primary"
        loading={isPending}
        onClick={onPrimary}
      >
        {primaryLabel}
      </Button>
    </div>
  )

  const title = (
    <div className={styles.modalTitle}>
      <span className={styles.title}>新建项目</span>
      <span className={styles.description}>创建项目后直接进入项目迁移流水线</span>
    </div>
  )

  return (
    <BaseModal
      afterOpenChange={afterOpenChange}
      busy={isPending}
      destroyOnHidden
      visible={visible}
      title={title}
      width={800}
      footer={footer}
      onCancel={onCancel}
    >
      <Form<CreateProjectRequest>
        key={visible ? 'create-project-open' : 'create-project-closed'}
        form={form}
        initialValues={initialValues}
        layout="vertical"
        preserve={false}
        disabled={isPending}
        onFinish={onOpenWorkbench}
      >
        <div className={styles.formSectionTitle}>项目基本信息</div>
        <Form.Item<CreateProjectRequest>
          name="name"
          label="项目名称"
          normalize={(value) => value?.trim()}
          rules={[
            { required: true, whitespace: true, message: '请输入项目名称' },
            { max: 160, message: '项目名称不能超过 160 个字符' }
          ]}
        >
          <Input placeholder="请输入项目名称" />
        </Form.Item>
        <Form.Item<CreateProjectRequest>
          name="description"
          label="项目描述"
          rules={[{ max: 2000, message: '项目描述不能超过 2000 个字符' }]}
        >
          <Input.TextArea placeholder="请输入项目描述" autoSize={{ minRows: 3, maxRows: 5 }} />
        </Form.Item>
        <div className={styles.formSectionTitle}>架构配置</div>
        <Form.Item<CreateProjectRequest>
          name="sourceArch"
          label="源架构"
          rules={[{ required: true, message: '请选择源架构' }]}
        >
          <Select options={sourceArchOptions} />
        </Form.Item>
        <Form.Item<CreateProjectRequest>
          name="targetArch"
          label="目标架构"
          rules={[{ required: true, message: '请选择目标架构' }]}
        >
          <Select options={targetArchOptions} />
        </Form.Item>
      </Form>
    </BaseModal>
  )
}
