import { useRef, useState } from 'react'
import { Form } from 'antd'

import type { CreateProjectRequest } from '@/types/project'

import CreateProjectDialog from '../CreateProjectModal/CreateProjectDialog'
import { example } from './fixture'
import OnboardingSpotlight, { type PlaybackState } from './OnboardingSpotlight'

const exampleProject: CreateProjectRequest = {
  name: example.project,
  description: '把气象站的最高温度比较函数迁移到支持 Zbb 的 RISC-V 处理器。',
  sourceArch: 'x86_64',
  targetArch: 'riscv64'
}

interface CreateProjectPreviewProps {
  playback: PlaybackState
  onPrevious: () => void
  onNext: () => void
  onClose: () => void
}

export default function CreateProjectPreview({
  playback,
  onPrevious,
  onNext,
  onClose
}: CreateProjectPreviewProps) {
  const [form] = Form.useForm<CreateProjectRequest>()
  const [targets, setTargets] = useState<{ name: HTMLElement; submit: HTMLButtonElement } | null>(
    null
  )
  const [showImport, setShowImport] = useState(false)
  const importButton = useRef<HTMLButtonElement>(null)
  const afterOpenChange = (visible: boolean) => {
    const name = form.getFieldInstance('name')?.input
    const submit = importButton.current
    setTargets(visible && name && submit ? { name, submit } : null)
  }

  return (
    <>
      <CreateProjectDialog
        visible
        form={form}
        initialValues={exampleProject}
        importButtonRef={importButton}
        afterOpenChange={afterOpenChange}
        primaryLabel="创建并导入源码"
        onPrimary={onNext}
        onOpenWorkbench={onNext}
        onCancel={onClose}
      />
      {targets && (
        <OnboardingSpotlight
          key={showImport ? 'import' : 'name'}
          index={0}
          target={showImport ? targets.submit : targets.name}
          placement={showImport ? 'topRight' : 'bottomLeft'}
          heading={showImport ? '创建并导入源码' : '填写项目基本信息'}
          description={
            showImport
              ? '确认迁移方向后，从这里继续导入源码。'
              : '为项目命名，并确认源架构和目标架构。示例将从 x86_64 迁移到 RISC-V。'
          }
          playback={{
            ...playback,
            previous: showImport ? () => setShowImport(false) : onPrevious,
            ...(showImport ? {} : { next: '创建并导入源码', advance: () => setShowImport(true) })
          }}
          onNext={onNext}
          onClose={onClose}
        />
      )}
    </>
  )
}
