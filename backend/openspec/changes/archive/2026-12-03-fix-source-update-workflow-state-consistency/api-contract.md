# 源码更新后工作流状态对接合同

本文对应已实现并验收的后端合同。路径相对 backend 根；可执行断言与验收范围见 verification.md，后端对接文档位于 docs/source-update-workflow-state-consistency.zh-CN.md。

## 1. 路由和字段

继续使用 `GET /api/projects/{projectId}/overview` 和既有项目级 SSE、readiness、latest、历史报告及修复差异接口，不新增路由或状态枚举。

| 字段 | 语义 |
|---|---|
| sourceWorkspace.state | 当前受管理源码状态，是源码门禁事实 |
| workspaceVersion / baselineGeneration | 工作区与分析基线版本，供刷新与身份校验；不是前端自行推断 DONE 的依据 |
| baselineCommit / headCommit 及对应 revisionId | 当前分析基线和最新已发布提交；候选提交未自动成为基线 |
| canConfirmBaseline | 是否可发起基线确认，实际请求仍须权限、CAS 及幂等校验 |
| workflow.recommendedStageId | 当前建议处理节点；基础配置有效而源码非 READY 时为 assets |
| stages[].status | 当前流程 PENDING/RUNNING/DONE/BLOCKED；不等于最近一次历史任务终态 |
| stages[].canStart | 启动该域新任务的资格，历史详情入口不受此字段禁用；assets 保留配置入口的 nullable 语义，不代替 canConfirmBaseline |
| reasonCode / message / messageEn | 稳定原因及中英文说明；非 READY 时不得保留旧 *_READY 文案 |
| analysisStatus / analysisComplete | 当前有效分析的完成度；无当前有效结果时为 null，历史结果字段原样保留 |
| currentFixList / reportReview | 当前报告与清单资格；失效报告可追溯，但不能冒充当前确认清单或 CURRENT 复核摘要 |
| recentTasks | 真实任务事实，源码变化后仍可包含 SUCCEEDED/RUNNING；不覆盖当前节点 |

## 2. 原因与动作

源码门禁优先于旧结果原因。所有阶段保留自身 ID；以下英文为稳定语义示例，实施夹具必须校验实际双语字段非空且与原因一致。

| reasonCode | message | messageEn |
|---|---|---|
| SOURCE_WORKSPACE_UNINITIALIZED | 请先初始化受管理源码基线 | Initialize the managed source baseline first |
| SOURCE_WORKSPACE_EDITING | 源码正在编辑，请等待提交或放弃会话 | Source editing is in progress; commit or abort the session |
| SOURCE_BASELINE_PENDING | 有新提交尚未设为分析基线，请确认最新提交 | Confirm the latest commit as the analysis baseline |
| SOURCE_WORKSPACE_RECOVERY_REQUIRED | 源码发布尚需恢复，请稍后重试 | Source publication requires recovery |
| AI_MIGRATION_CONTEXT_CHANGED | 迁移输入已变化，请根据当前报告重新判断修复需求 | Migration input has changed; review repair needs using the current report |
| AI_MIGRATION_INPUT_IDENTITY_UNAVAILABLE | 无法确认历史迁移的输入身份，请使用当前有效报告 | The historical migration input cannot be verified; use a current valid report |

最后两项是本 change 新增的节点原因，不改变任务失败码。READY 时现有域原因继续生效；没有任何迁移历史时使用既有 missing 原因。有历史但身份不可证时返回 unavailable，有完整身份但与当前不符时返回 changed。已有匹配当前运行时，不被其他历史记录的缺失身份干扰。原因不代替当前 `canStart` 资格判断。

迁移 `canStart` 与 readiness、创建入口共用轻量可投影计数，沿用上游对有效人工条目和扫描条目的资格规则，不增加确认清单前置，也不读取完整证据正文计算 overview。

对于 ai-migration，BASELINE_PENDING 下可具体提示“源码已有新提交，待确认基线并重新评估；历史迁移结果仍可查看”，不能在缺少发布映射时声称该提交来自 AI。只有受控发布映射证实来源时才称“本轮修复已提交”。人工节点仍保留自己的资格和历史入口。

## 3. 待确认基线的响应片段

以下只列业务字段子集；完整响应保持既有 envelope 与字段。测试 UUID 和 commit 使用独立夹具生成，不复制用户项目身份。

```json
{
  "sourceWorkspace": {
    "state": "BASELINE_PENDING",
    "workspaceVersion": 8,
    "baselineGeneration": 1,
    "canConfirmBaseline": true,
    "canStartAnalysis": false,
    "canGenerateReport": false
  },
  "workflow": {
    "recommendedStageId": "assets",
    "reportReview": null,
    "stages": [
      {"id":"assets","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":null},
      {"id":"kb","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false,"analysisStatus":null,"analysisComplete":null},
      {"id":"rv-dependency-analysis","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false},
      {"id":"memory-order-analysis","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false},
      {"id":"floating-point-analysis","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false},
      {"id":"report","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false},
      {"id":"ai-migration","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false},
      {"id":"manual","status":"PENDING","reasonCode":"SOURCE_BASELINE_PENDING","canStart":false}
    ]
  }
}
```

完整响应的 `currentFixList.available` 必须为 false；保留既有 reportId/失效原因等字段供历史追溯。实际节点还须有上述双语 message 字段。recentTasks 可以同时包含成功的迁移任务，这不是矛盾：它描述已完成的历史执行。

## 4. 基线确认与SSE刷新

1. 发布成功登记 SOURCE_COMMIT_UPDATED；事件内源码版本、提交和 revision 为权威身份摘要，沿用 changedFields=[sourceWorkspace, readiness] 和既有 overview 重读路径。
2. 前端失效并重读 overview、源码摘要和相关 readiness/latest；不通过 `TASK_SUCCEEDED` 将流程节点强行设为 DONE。
3. 在 sourceWorkspace.canConfirmBaseline=true 时确认最新 head，携带既有预期身份与幂等键。
4. SOURCE_BASELINE_UPDATED 后重读，assets DONE，分析按新身份判定；仅设置基线时不创建任务，自动链模式按真实进度展示。
5. 重复/乱序事件只引发权威重读，不用旧载荷回写本地新版本。断线使用既有事件游标补读；分页事件与 overview.latestTaskEventId 继续沿用原合同。

事件权限和历史只读权限不变；不向未授权账号暴露 workspace/报告/提交。后端响应允许 concurrent read 返回旧完整快照，提交事件之后发起的新读取则必须是该版本或更高版本。

## 5. 前端现有覆盖规则

- `../frontend/src/pages/project-detail/useProjectPipelineData.ts` 将 ai-migration 状态用于合并的迁移修复节点。不能再从 recentTasks 的成功记录回填 DONE；若展示人工能力，需保留 manual 自身 canStart，不用 AI 资格代替。
- `../frontend/src/pages/project-detail/Workflow/nodes/index.ts` 将迁移提示固定为“按需修复”。后续前端接入应显示 reasonCode/message/messageEn 对应解释，并区分“查看历史修复”与“发起新修复”。本 change 只提供说明，不修改前端文件。
- 源码管理不能因仍有 activeSourceRevision 而固定显示“已完成”；使用 assets 与 sourceWorkspace 表达待确认。
- x86 可选性、后续验证顺序、图节点展示顺序保持不变。

## 6. 联调夹具清单

实施时在后端测试资源中提供可重建夹具及接口断言，不使用截图项目 ID。每组同时断言 overview、域 readiness/latest、真实任务记录和必要历史详情。

| 编号 | 场景 | 关键验收 |
|---|---|---|
| F01 | READY旧基线已有扫描、报告、成功迁移 | 仅匹配当前身份的结果可完成；当前报告/清单摘要真实 |
| F02 | AI修复发布提交 | 8个受影响阶段按矩阵变化，任务仍成功，旧报告/diff不变 |
| F03 | 人工保存或后续源码导入 | 相同门禁；不捏造AI发布来源 |
| F04 | 仅确认新基线 | assets DONE，旧分析/报告/迁移不推进新轮，无新任务 |
| F05 | 确认并选择两类自动报告链 | 当前操作者身份和任务链幂等；KB/报告状态随实际新任务变化 |
| F06 | 当前迁移自身EDITING及历史任务仍运行 | 仅本轮有效会话可RUNNING，其余历史不能占当前节点 |
| F07 | 同源码换报告/投影及身份缺失 | 迁移不沿用旧DONE；overview无未处理异常 |
| F08 | 无变化、marker、取消、部分成功和发布恢复 | 不伪造新head或完成，保持原运行/发布语义 |
| F09 | 未初始化、恢复中、放弃编辑 | 原因双语、入口资格、重新计算一致 |
| F10 | SSE提交、确认、重连、重复和并发 | 同快照响应、成功事务后广播、任务与提交不重复 |
| F11 | 空/非空确认清单、合法PARTIAL、非KB来源 | 不新增迁移确认清单或KB/x86前置，推荐不被支线抢占 |
| F12 | 至少800条及大快照 | 不加载正文/完整条目/diff，无N+1，记录查询数量与耗时 |
| F13 | 普通账号/管理员/跨项目访问 | 延续现有访问模型，未授权请求不泄露历史与当前事实 |

## 7. 本地验收入口

以下保留基础执行模板；本次实际执行命令、源码指纹、覆盖率与 Compose 结果见 [verification.md](verification.md)。工作目录为仓库根，所有验收资源属于本 change。

```powershell
docker build --target unit-test -t rvport-source-workflow-unit:local -f backend/Dockerfile .
docker run --name rvport-source-workflow-unit --memory=6g --cpus=2 -e MAVEN_OPTS=-Xmx1536m rvport-source-workflow-unit:local
docker cp rvport-source-workflow-unit:/workspace/backend/target/surefire-reports .migration-reports/source-workflow/unit-reports
docker cp rvport-source-workflow-unit:/workspace/backend/target/site/jacoco .migration-reports/source-workflow/jacoco
docker cp rvport-source-workflow-unit:/workspace/backend/target/jacoco.exec .migration-reports/source-workflow/jacoco.exec
```

使用实际存在的 unit-test 默认入口运行 Maven clean verify。实现阶段检查并导出 Python/其他覆盖报告（如适用），对缺失、空或过期证据执行既有拒绝门禁。项目整体及完整受影响包均满足90%行/分支，不把编译或Compose成功当作单测通过。

Compose 隔离配置必须先完成并检查解析结果，再从仓库根以 `--project-name rvport-source-workflow-acceptance`、独立 `--env-file` 和本地覆盖配置顺序构建全部默认服务，一次 `up -d --wait`。覆盖配置的真实路径与完整命令在验收记录中填写，不能直接使用默认用户环境或覆盖其镜像。专用网络、数据卷、端口与账号必须在启动前验证。
