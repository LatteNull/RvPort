# ai-migration-repair Specification

## Purpose
定义 AI 迁移修复的模型绑定、基于当前评估报告的发起条件，以及报告条目的迁移状态。描述报告过期、仅含人工条目或缺少模型配置时的提示，以及修复结束后报告如何展示逐条结论。

## Requirements

### Requirement: 保存账号级迁移模型绑定

模型配置中的「迁移修复」 SHALL 使用后端 `AI_MIGRATION` 阶段绑定。当前执行器使用 Chat Completions 时，前端 SHALL 要求选择使用该协议且已启用的 Profile 和已启用的 Agent Runtime。

#### Scenario: 保存并重新打开模型配置

- **WHEN** 用户为迁移修复保存兼容的 Profile 和 Agent Runtime
- **THEN** 前端 SHALL 将选择保存到当前账号的后端绑定
- **AND** SHALL 在重新打开时展示后端返回的绑定

#### Scenario: 保存失败或存在旧的浏览器预览

- **WHEN** 后端保存失败或浏览器里只有之前的预览选择
- **THEN** 前端 SHALL 以服务端返回的绑定为准
- **AND** SHALL 在保存失败时保留本次编辑供重试

### Requirement: 使用当前评估报告发起 AI 迁移

前端 SHALL 在项目工作台提供 AI 迁移入口，展示当前源码、评估报告和账号级模型的可用状态。后端 SHALL 纳入当前报告中未排除的扫描发现（`SCANNER`）和人工补充项（`MANUAL`）。待复核（`PENDING_REVIEW`）与待修复（`TO_FIX`）均可迁移，已排除（`EXCLUDED`）的条目跳过。迁移就绪检查、任务创建和 Worker SHALL 采用相同的条目筛选规则，发起 SHALL 不依赖确认清单或单独的成功知识库扫描记录。

迁移入口、运行历史和执行记录 SHALL NOT 展示知识库扫描。

#### Scenario: 启动迁移任务

- **WHEN** 当前源码有上下文有效且包含可迁移条目的评估报告，且模型已绑定，用户提交迁移
- **THEN** 前端 SHALL 交给服务端创建任务，提交期间防止重复发起
- **AND** SHALL 使用真实任务标识关联运行；后续执行、审阅与修订遵循 `repair-run-workspace`

#### Scenario: 按报告复核状态确定迁移输入

- **WHEN** 当前报告含待复核、待修复和已排除的条目
- **THEN** 前端 SHALL 使用服务端返回的可迁移数量，有排除项时提示排除数量
- **AND** 服务端 SHALL 锁定报告上下文和复核版本，按上述规则处理未排除的条目
- **AND** 当可提交数量为零时，服务端 SHALL 在创建任务前返回 `AI_MIGRATION_NO_ENTRIES`

#### Scenario: 前置条件不足

- **WHEN** 没有当前源码、当前报告、可迁移条目或可用模型，或者报告上下文已过期
- **THEN** 前端 SHALL 展示相应原因及可用的恢复入口
- **AND** SHALL NOT 由前端自动使用历史报告替代当前报告

#### Scenario: 报告仅有人工补充条目

- **WHEN** 当前报告仅有人工补充项，其中至少一项未排除，且其余前置条件满足
- **THEN** 前端 SHALL 允许用户发起迁移，服务端将未排除的人工补充项纳入本次输入

#### Scenario: 报告无可迁移条目

- **WHEN** 当前报告为空或所有条目均已排除
- **THEN** 前端 SHALL 提示当前报告没有可迁移条目，并提供评估报告入口
- **AND** 前端 SHALL 使用服务端就绪检查的数量，发起时服务端 SHALL 重新核对

### Requirement: 展示报告条目的迁移状态

报告 SHALL 支持 `AI_MIGRATION_RESULT` 来源，并从条目原始快照显示未迁移、已迁移、无需迁移、迁移待处理及迁移失败。迁移状态 SHALL NOT 覆写人工复核状态；旧条目没有迁移状态时不添加虚构结果。

#### Scenario: 迁移结束后刷新报告

- **WHEN** 收到迁移任务终态事件
- **THEN** 前端 SHALL 刷新报告资格及条目查询，使回写状态可见
