# Proposal

## Why

当前结果评估工作台的生成、复核、源码浏览、人工补充和清单确认仍由 Mock 数据及 localStorage 驱动。后端已交付报告生成与持久复核契约，现有页面不能形成后续迁移修复可消费的确认清单。前端主规范仍保留旧的 `INCLUDED_FINDINGS` 门槛，须在本 change 完成并验收后更新。

## What Changes

- 以报告专用 readiness、input-preview、任务状态和 latest 驱动生成及恢复；标准与 AI 增强模式遵循个人 `REPORT_AI_REVIEW` 绑定。
- 以报告固定版本的全局 review-items、源码树、分段上下文和服务端统计替换当前 Mock 工作台；支持单条及跨页批量复核、排除原因、人工框选补充和不可变清单确认。
- 历史详情与其他分析阶段去除已退役的 migration-input 节点读写入口，转向报告复核详情或只读来源事实。
- 先核对搜索语义与旧 readiness 提示的实际契约；先不修改后端，缺口在本 change 中记录并向用户说明，由用户转交后端审查。此轮不在后端 OpenSpec 根另建 change。

## Capabilities

### Modified Capabilities

- `assessment-report`：从 Mock 演示改为服务端报告与复核工作台。
- `project-pipeline-workbench`：报告与迁移修复的交接读取当前确认清单。
- `model-configuration-center`：展示并保存个人报告 AI 复核阶段绑定。
- `knowledge-base-finding-detail`、`migration-risk-analysis-stages`：移除已退役节点确认操作，保留来源详情。

## Impact

主要改动位于 `frontend/src/api/project/assessment-report.ts`、独立领域类型、结果评估工作台、模型配置与来源详情。沿用现有 `AssessmentWorkspace` 页面与样式，按 [分步联调任务](tasks.md) 的 7 步顺序接入。当前先不修改后端；搜索和通用 readiness 等差异先记录，后续确需修改时先向用户说明。不扩展扫描器、修复执行或部署服务。保留工作区已有修改，不自动归档其他 change，不执行 Git 提交、推送或默认部署更新。

## 实施记录

第一步接口核对与证据范围见 [接口对照](contract-matrix.md)，后端实际差异见 [后端交接清单](backend-handoff.md)。后续按 [分步联调任务](tasks.md) 推进，历史实现不代表本轮验收。

第二步结果与历史环境阻塞见 [报告生成与恢复联调](generation-integration.md)，AI 成功路径已由 [验证记录](validation.md) 中默认环境的只读核实补齐。

第三步读取功能见 [问题列表与源码浏览联调](review-browser-integration.md)，第四至六步记录见 [分步联调任务](tasks.md)。七步清理与整体验收已完成，最终结果、完整命令和未交付边界见 [清理与整体验收](cleanup-acceptance.md)。仅归档本 change，不提交、推送或更新默认部署。
