## Why

本地 Codex 0.165.0 + OpenCodex 2.94.0 + CHAT 模型在工具调用后回传 reasoning item，被自有准入层一律拒绝 `encrypted_content`，导致 AI 增强评估任务快速失败；同一 profile 的 DSH 路径正常。拒绝原因又被降为 `REQUEST_INVALID` 和 `UNKNOWN`，使确定性兼容问题自动重试三次且难以定位。

## What Changes

- 修订“拒绝所有加密 reasoning 历史输入”的旧约束，允许固定 OpenCodex 已验证的 CHAT reasoning envelope 原样回传；继续拒绝原生不透明密文、未知能力、畸形输入和超限请求。
- 保持第三方执行协议转换；自有代码只做准入验证、生命周期与安全诊断，不删除 reasoning、不改写消息、不增加自研转换器或 Compose 代理服务。
- 将准入层稳定拒绝原因经独立可信控制通道传到执行结果、报告摘要和任务日志，提供中英文说明；明确准入失败不可自动重试，未知故障仍按既有有界策略处理。
- 增加真实固定 Codex + OpenCodex 的“推理回传—工具执行—工具结果回传—最终完成”回归，验证 22 条 AVX 同类报告、多批次成功与失败恢复，保持 DSH 和原生 Responses 回归。
- 完成本地 Docker 单元测试、整体和完整受影响模块至少 90% 行/分支覆盖率、完整独立 Compose 验收。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `codex-chat-protocol-bridge`：定义受控 reasoning envelope 回传范围、无损转发和具体拒绝原因，修订与真实固定版本行为冲突的能力矩阵。
- `agent-runtime-selection`：扩展受管 OpenCodex 的可信故障事实、分类和脱敏诊断，保留跨 Adapter 隔离。
- `report-ai-review`：将桥接准入失败关联到真实 attempt/批次并直接结束，补充 Codex 多轮报告验收与完整发布要求。

## Impact

仅涉及后端 `src/main/resources/agentruntime/`、`agentruntime` / `codexprovider` / `report.review` / `worker` 中实际受影响代码、对应单元测试及验收夹具、后端文档和本 change。保持 `dev`，不修改前端、工具源码、远程环境或当前用户测试数据。所有路径以 `backend/` 为根，完整 Compose 操作回到仓库根。

不新增业务 API 或数据库迁移；现有诊断字段兼容保留，可增加可选结构化原因字段。保持 Codex/OpenCodex/DSH 版本与已批准第三方补丁，本方案不要求修改第三方源码。实施如发现第三方本身缺陷，应先记录证据及方案，不能顺带扩大补丁范围。

历史失败任务保留原始事实，不回写为新原因或成功。修复后新任务使用新实现；本次仅创建规划，尚未实施或通过质量验收。
