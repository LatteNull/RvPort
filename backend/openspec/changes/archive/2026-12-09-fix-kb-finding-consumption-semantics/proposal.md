## Why

KB 扫描已能输出明确 inactive 的引用，但问题数仍包含它们，后端列表与报告候选也未统一排除。应自动完成扫描到评估的流转，让人工复核只发生在结果评估阶段。

## What Changes

- 保留确定问题及 partial/unknown/ambiguous，自动排除有效 inactive 和明确纯提示；缺字段或矛盾证据不能被当作安全排除。
- **BREAKING**：既有 findings 列表不传范围时改为只返回候选；提供显式 ALL/EXCLUDED/HINTS 范围追溯原始事实，保留详情、权限与排序语义。
- 同一数据库谓词驱动筛选、分页 total 和统计，禁止分页后过滤、重复读取全量扫描快照。
- 自动从当前有效 KB 结果选取报告候选及 AI 输入，不新增 KB 人工纳入或确认门禁；分析来源和报告模式选择保留。
- AI 确认问题默认 TO_FIX，疑似误报和证据不足 PENDING_REVIEW，人工决定按可靠匹配继承，最终清单手动提交。
- 候选为零仍允许普通报告及显式空清单确认；原始扫描、固定报告及下载制品不回写。
- 提供策略版本、前端对接说明和跨根合同夹具。本 change 仅实施后端，使用独立资源验证，不修改当前部署。

## Capabilities

### New Capabilities

- 无。

### Modified Capabilities

- `kb-scan-runtime`：候选资格、默认列表范围、互斥计数及分页一致性。
- `report-ai-review`：KB 候选自动准入、原始证据保留、AI 子集与策略版本固定。
- `migration-report-runtime`：预览/创建/发布同一候选口径、零候选与历史边界。

## Impact

- 实现仅限 backend：KbScanRepository/Service、FindingListRequest、结果读模型、ReportInputSelectionPolicy、ReportReviewGenerationService、ReviewSnapshotFactory、ReportReviewRenderer 及相关测试和契约。
- 工具侧配套为 [fix-branch-selection-proof-propagation](../../../../../tools/kb-scanner/openspec/changes/archive/2026-12-08-fix-branch-selection-proof-propagation/proposal.md)，独立维护分类/summary/JSON/HTML 合同与门禁。本 change 不越界修改工具实现或主规格。
- 保持 dev，不修改前端、其他工具、仓库根规范、远程环境或当前用户测试部署；其他分析准入及构建/测试顺序不变。
- 实施须包含 Docker 独立单元、整体及受影响模块行/分支至少 90%、至少 800 条大快照回归，以及配套工具新镜像的完整独立 Compose 验收。
