## Why

AI 迁移修复与人工保存将持续产生 Git 提交，现有源码导入/激活模型无法分别表达最新代码和用户确认的分析基线。需要在统一 Git 存储上固定历史源码身份，防止修复提交、扫描结果、评估报告与界面状态错配。

同时纳入报告 readiness 慢查询修复：用户提供的数据库实测显示，828 条复核项和约 52.8 MB 报告快照下，继承计算复用展示查询，逐项提取大 manifest 的 displayEvidence，SQL 耗时 40.606 秒，超过前端 30 秒上限；去除该提取后的对照为 1.602 毫秒。当前源码调用链与该诊断吻合，具体性能将在独立本地资源复验，不把用户实测作为本轮已执行证据。

## What Changes

- Git 首次导入以实际获取的 commit 为基线；压缩包安全解包后由平台初始化 Git 并提交。保留来源类型，统一按固定提交读取受管理源码。
- 分别维护初始提交、当前基线及最新提交。AI/人工修复、后续导入只推进最新提交；源码管理展示提交历史和基线状态，不承担 diff 展示。后端固定源码/diff 查询供 AI 修复代码框使用。
- **BREAKING**：已有工作区的上传、Git 同步及旧 activate 不能自动激活新源码或选择历史提交；只有显式确认当前最新提交才能推进基线。首次导入自动建立初始基线，不默认启动分析。
- **BREAKING**：待确认提交或工作区编辑/异常状态统一阻止四类扫描及新建普通/AI 报告；readiness、入队、Worker、重试和 overview 使用同一资格规则。已有结果仍可查看，不伪造删除或成功。
- 基线确认可选择仅设置、KB→普通报告、KB→AI 增强报告；持久化任务链，继承确认者身份，固定输入，处理并发、幂等、失败、过期和恢复。
- 增加统一修复会话、人工提交及接入 PR #31 现有 AI 迁移的发布接口。保留运行级 Git/marker，经源码子树发布映射生成项目提交；协调回滚、制品版本、租约与恢复，不把运行提交直接当作项目提交。
- 沿用已合并的当前报告全部可投影 SCANNER 条目输入规则，不新增确认清单硬前置，人工项仍跳过；增加固定源码和有效报告校验。保留第五类 AI_MIGRATION_RESULT 来源及迁移状态继承，明确跨基线、回滚和并发回写边界。
- 复用项目级持久化 SSE，区分代码更新、基线更新和工作区状态，支持游标补发、项目隔离、双语说明及前端事实重读。
- 历史数据不清空：未受管理的旧项目需显式初始化受管理工作区，历史报告及固定来源保持可读；仅在独立本地验收资源演练初始化。
- 拆分复核继承、迁移输入与展示查询；覆盖 readiness、input-preview、报告创建及 AiMigrationReportSource 新调用点。轻量投影保留迁移状态/运行身份、人工决定和人工内容，加入迁移投影版本并发控制，保持历史展示语义。
- 改造报告 AI 复核的 Agent 文件协议：摘要索引、独立完整证据、公共分析信息引用、固定源码按需分段读取；不再以单项原始证据256KiB或累计16MiB直接拒绝任务。分批预算与实际磁盘/输出/执行配额分离，保留全部应复核ID和可靠检查点；补齐结构化超限诊断、不可自动重试错误传播及大数据量验收。

## Capabilities

### New Capabilities

- `source-git-baseline-management`：受管理 Git、三类提交位置、不可变源码、手动确认、源码与 diff 查询、导入及初始化边界。
- `source-repair-publication`：AI/人工修复会话、提交发布、并发控制、Git/数据库恢复及审计。
- `source-baseline-analysis-chain`：基线确认触发的 KB→报告持久任务链、身份继承、幂等与过期控制。

### Modified Capabilities

- `project-source-environment`：源码导入、版本激活与受管理基线衔接，保留来源锁定和权限规则。
- `manual-fix-source-update-flow`：人工保存生成候选提交，确认基线后才进入重新分析；代码 diff 由 AI 修复代码框消费。
- `source-analysis-input-policy`：四类扫描共用基线门禁，固定提交输入及在途结果资格，不恢复 x86 硬前置。
- `migration-report-runtime`：报告 readiness/创建/发布识别待确认提交，历史读取及复核事实独立保存；继承计算使用轻量查询，避免重复提取大快照展示证据。
- `report-ai-review`：Agent 按需读取文件的输入协议、摘要分批、公共证据去重、资源预算、检查点及完整成功标准。
- `workflow-mainline-recommendation`：需要确认或恢复源码时推荐 assets，新增源码状态摘要，不改变其他阶段执行顺序。
- `task-runtime`：项目 SSE 增加源码提交、基线及工作区事件，统一持久化、事务后发布和恢复；报告确定性输入/资源错误保留诊断并禁止自动重试。
- `ai-migration-runtime`：沿用报告投影输入与个人 AI_MIGRATION，固定源码、租约、重试、结果校验及真实发布接入。
- `ai-migration-git-history`：运行级与项目级 Git 身份映射、marker、回滚、版本化制品及历史保护。
- `migration-report-loop`：第五类来源的输入/结果身份、迁移状态版本与继承、回滚协调及轻量查询。
- `ai-migration-executor-runtime`：固定源码运行目录与独立执行器隔离验收，不恢复退役技能管理功能。

## Impact

- 仅 backend 独立 OpenSpec 根；保持 dev。不修改根、frontend、tools 的代码或规范，不接触远程环境，不自动推送用户源码。
- 涉及 source、source/runtime、source/deploy、analysis、kb、dependency、report/review、workflow、project、task/worker，以及 Liquibase/jOOQ 和相关单元测试。沿用现有 Git、数据库、RabbitMQ、Redis 与对象存储，不新增 Compose 基础设施。
- 新增/调整后端接口契约和联调夹具；AI 集成接入已有 ai/migration 及 executor 创建、执行、终态、恢复和回滚流程，不重写模型修复算法，不开放任意服务器路径或无鉴权回调。单元覆盖率范围包括这些实际受影响模块。
- 所有代码验收在独立本地 Docker 中进行：整体及受影响模块行/分支至少 90%，实际覆盖率采集与缺失门禁，仓库根完整 Compose 构建及一次全部默认服务 up -d --wait。提案阶段只校验文档，不宣称实现验收通过。
