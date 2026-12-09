# 源码编辑期间的工作流对接契约

本文件描述已实现的后端合同；验证范围及实际结果见 [验收记录](verification.md)。所有接口沿用既有路径和鉴权，示例为字段断言片段，不是完整响应。

## 字段解释

| 字段 | 语义 |
|---|---|
| workflow.recommendedStageId | 导航焦点；有效迁移活动时为 ai-migration，不授权创建任务 |
| workflow.stages[].status | 当前输入上的结果/执行事实；DONE 可与 canStart=false 同时存在 |
| canStart / readiness 的可执行字段 | 当前请求者能否发起动作；EDITING 时禁止冲突新任务 |
| reasonCode、message、messageEn | 节点说明结果或当前阻塞；编辑占用不能说成“有新基线” |
| sourceWorkspace.state | READY / EDITING / BASELINE_PENDING / RECOVERY_REQUIRED 等已有状态 |
| hasPendingBaseline | 已登记项目 head 与 baseline 是否不同，与 Agent 的运行级提交无关 |
| canConfirmBaseline | 仅 BASELINE_PENDING 且既有条件满足时为 true；编辑/恢复期间为 false |
| baselineRevisionId / headRevisionId / baselineGeneration / workspaceVersion | 固定基线、公开 head 与并发版本，租约导致 version 增长不代表新源码 |
| workflow.reportReview | 当前有效报告的生成、复核与确认摘要；不因纯编辑占用清空 |
| workflow.currentFixList | 按现有报告/草稿计算资格，available=true 不代替修复执行门禁 |

## 可验证响应片段

当前迁移已领取有效自身租约、尚未发布，并且 KB、报告原先有效完成：

```json
{
  "sourceWorkspace": {
    "state": "EDITING",
    "hasPendingBaseline": false,
    "canConfirmBaseline": false,
    "canStartAnalysis": false,
    "canGenerateReport": false
  },
  "workflow": {
    "recommendedStageId": "ai-migration",
    "stages": [
      {"id": "assets", "status": "DONE", "reasonCode": "SOURCE_WORKSPACE_EDITING"},
      {"id": "kb", "status": "DONE", "canStart": false, "reasonCode": "SOURCE_WORKSPACE_EDITING"},
      {"id": "report", "status": "DONE", "canStart": false, "reasonCode": "SOURCE_WORKSPACE_EDITING"},
      {"id": "ai-migration", "status": "RUNNING", "canStart": false, "reasonCode": "AI_MIGRATION_OWN_EDITING"}
    ]
  }
}
```

未展示的 analysisStatus/analysisComplete、reportReview、currentFixList 等须与当前有效输入对应并保留。并非所有项目都已有有效清单；未确认和失效状态不得被示例推断为已确认。

实际发布不同提交后：state=BASELINE_PENDING、hasPendingBaseline=true、canConfirmBaseline=true、recommendedStageId=assets，受影响节点按既有候选基线门禁转为 PENDING。若 ref/发布恢复未完成，state=RECOVERY_REQUIRED、canConfirmBaseline=false，提示恢复；候选存在与否仍看真实 head/base。

发布前失败/取消且尚未清理：EDITING、hasPendingBaseline=false、canConfirmBaseline=false，不伪造 AI RUNNING，推荐 manual 查看修复/等待会话释放。释放后按真实当前报告与主线重新推荐；不能固定 assets。若操作开始前就有待确认 head，则保留原候选，不归零。

## 读取及操作边界

- `GET /api/projects/{projectId}/overview`：同一只读快照返回推荐、源码事实、节点和摘要。
- 既有阶段 readiness 与报告 `GET /api/projects/{projectId}/reports/evaluation/readiness`：EDITING 表达不能新建，不抹去仍有效结果。报告原本普通/AI 条件、个人模型与执行能力提示继续适用。
- 四类分析与报告的既有 latest：保留当前结果与历史的真实关系；仅租约变化不能使 CURRENT 变 STALE，真实源码/Context 变化仍按域规则失效。不增加新路由或改变分页/响应包裹。
- 新建扫描/报告/冲突修复必须由服务端再次验证资格，显式提交旧 revision 或跳过 readiness 不能绕过。不能只禁用前端按钮。
- 历史任务、报告、固定源码、修复 diff 仍按权限读取；只有结果仍有效时才保留当前摘要。

## SSE 与客户端约定

领取/释放租约和 NO_CHANGES 使用 SOURCE_WORKSPACE_UPDATED（SSE `source.workspace.updated`）；项目提交使用 SOURCE_COMMIT_UPDATED（`source.commit.updated`）；基线确认使用 SOURCE_BASELINE_UPDATED（`source.baseline.updated`）。不能将任何源码事件都解释为“有新基线”。收到事件后重新查询 overview/readiness/latest，以当前响应为准；过期事件不覆盖更新状态。

前端已有 ai-migration → 迁移修复合并展示可以复用。展示 DONE 不意味着按钮可用；推荐仅用于导航。源码管理在 EDITING+hasPendingBaseline=false 时显示编辑占用，不显示确认新基线。RECOVERY_REQUIRED 可引导排障，但确认按钮必须服从 canConfirmBaseline。本轮提供后端合同，不修改前端文件。

## 脱敏联调夹具

六组实际响应字段截取见 [workflow-source-editing.json](../../../../docs/fixtures/workflow-source-editing.json)。夹具使用独立本地合成项目，保留公开状态和合成标识，不包含凭据、完整源码或内部路径。`readinessLatest` 和 `sourceEvents` 单独保存已采集的读取与事件片段；状态矩阵中的其他变体由单元测试及 PostgreSQL 身份矩阵覆盖，不把字段截取当作完整响应 schema。

每组包含对应 overview、readiness、latest 关键字段以及 SSE 类型/游标/工作区版本；不包含凭据、完整源码或环境数据：

1. 当前迁移排队及 RUNNING，均尚未领取租约。
2. EDITING 无新提交，有效自身迁移；报告分别待复核、未确认、有效确认，均保留真实摘要。
3. 人工编辑、过期/非自身会话与任务终态待释放，不能伪装 AI 运行。
4. 发布前失败和取消、清理后 READY、NO_CHANGES，以及第五来源导致报告 Context 改变。
5. 真实发布、收尾失败、恢复中及恢复完成；EDITING 叠加原有待确认提交。
6. 新基线确认、旧结果失效，历史报告/diff 可读；SSE 重放/乱序与非触发者授权访问。
