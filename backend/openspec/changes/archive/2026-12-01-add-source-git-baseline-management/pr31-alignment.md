# PR #31 对齐记录

本文保留提案阶段对照本地 dev `52c36d2` 的协调基线，不单独证明实现或验收完成。当前实施状态见 [tasks.md](tasks.md)，最终证据见 [acceptance-results.md](acceptance-results.md)。下列路径均相对 backend 根；Java 类默认位于 `src/main/java/cn/rvport/backend/`，合同见 [api-contract.md](api-contract.md)。

| 最新代码/规格事实 | 本 change 的协调决定 | 任务与验收 |
|---|---|---|
| ai/migration 已有真实 handler/runtime 与独立 runs/{runId} 仓库 | 保留运行历史；source 子树经适配器生成项目单父提交，保存双仓 SHA/revision 映射，不能再假设运行结果是项目 head 的后代 | 1.6、3.3–3.9；F21、F43–F44 |
| AiMigrationRuntimeService 读取 workingCopyPath；AgentRuntime 重试会准备工作区 | 固定项目提交首次物化，恢复验证并保留部分代码；不重新复制覆盖 run source | 3.8；F43、F50 |
| MigrationRepoService 的 marker 可含代码；agent-finish 在结果校验前 | marker 是运行审计，发布另校验；失败/取消不自动发布，空修改不建项目提交 | 3.9；F44 |
| HistoryService 已有3种回滚，当前返回空制品列表；soft 后通用 marker 会 add -A；历史读取限制 HEAD 祖先 | 实现版本化制品重建；soft 保留未提交差异；已发布 hard 只向前追加项目提交，CAS 防覆盖；保护历史 ref 并可读 | 3.10–3.12；F45 |
| AiMigrationReportSource 使用报告全部可投影项；旧 design 却要求确认清单 | 沿用 PR #31 输入，MANUAL 跳过；原 solver/事实过滤与去重保持；人工修复清单和推荐保持独立 | 3.3、5.10；F42 |
| currentItems 取当前计算 contextHash，未等价验证持久报告本身是否已过期；适配存在 sourceRefId 与报告项ID差异 | 共用真实当前报告判定，创建/执行冻结投影和版本；修正双轨映射，不借旧 KB 重新选源 | 5.8、5.10；F42、F48 |
| ReportInputSelectionPolicy/ReportSourceRepository 已有 AI_MIGRATION_RESULT；查询以 KB run 关联源码 | 保留第五来源，增加输入/结果 revision、发布映射和制品版本；候选数不把迁移摘要当缺陷，跨新基线只追溯结果 | 5.11；F46 |
| ReviewSnapshotFactory 在是否继承人工决定之前读取旧项 migrationState/migrationRunId | 轻量查询保留必要标量；迁移状态与人工决定独立，同源码同证据继承，跨基线不扣新风险 | 5.7、5.9、5.13；F35、F46 |
| MigrationStatusWriter 更新 JSON 不推进草稿版本；回写失败仅日志不保证修复 | migrationProjectionVersion 参与 selection/reportGuard；持久协调、旧版本围栏，历史 manifest 不改 | 5.12；F47 |
| readiness/preview/create 与 AiMigrationReportSource 复用带大 manifest 展示提取的 items | 继承、资格计数、迁移冻结分别用必要投影；字段及调用点逐个覆盖，不用通用展示 mapper | 5.7–5.9、10.5；F33–F35、F48 |
| ReportAiBatchPlan 仍按256KiB/16MiB旧输入限制；业务码包装及重试未覆盖报告超限 | 保留 v2 按需读取、有界索引、真实资源计量、检查点和不可重试诊断方案 | 6.7–6.13、10.6；F36–F41 |
| Dockerfile 测试和运行层已有 Git；动态执行器独立构建，API/Worker 使用宿主 bind，Worker 有 socket | 不重复安装需求；专用executor镜像/宿主目录/网络/标签，检查实际挂载与清理边界，真实容器验收 | 9.1–9.5、10.1、10.8；F49–F50 |
| 执行器技能当前构建期获取；主规格保留早期“技能随源码入库”描述 | 本轮不改技能源码/来源管理；沿用随镜像交付，验收显式固定 SKILLS_REVISION，不恢复运行期技能卷或远端管理；记录构建身份 | 10.8；F49 |

## 独立规格边界

- 新增 source-git-baseline-management、source-repair-publication、source-baseline-analysis-chain 负责项目事实，不接管运行 marker 历史。
- ai-migration-runtime 更新报告权威输入、固定完整源码、现有执行接入；保留 solver 与结果合同，不重写迁移算法。
- ai-migration-git-history 更新运行/项目映射、marker、回滚、制品和历史保护；migration-report-loop 负责报告状态投影、第五来源和继承。旧“回滚不触碰报告域”收敛为不改原始证据/历史快照，允许有版本的处置状态投影。
- ai-migration-executor-runtime 只补本次固定工作区/动态容器隔离合同；不重做技能管理，不修改 tools。
- migration-report-runtime/report-ai-review 保留不可变报告、人工决定优先及完整成功标准；迁移输入不会自动改为人工确认清单。
- 所有 delta 留在当前 change，主规格待实现验证后再 sync；不修改根、前端或工具的独立 OpenSpec。

## 验证范围

任务共81项，全部待实施；矩阵 F01–F50。整体及实际受影响模块行/分支至少90%，包括迁移运行时、执行器适配、自有读取/验收脚本；完整默认 Compose 加独立动态执行器均需实际运行。本轮只做文档结构、引用和规格校验，不声称代码、性能或覆盖率达标。
