# 源码管理抽屉设计

## 布局和交互

沿用项目详情的 `assets` 抽屉及刷新入口。顶部展示工作区状态和可执行操作，主体左侧为单轨提交历史，右侧为版本详情与「代码变更」。保留两个独立的选择：提交行决定差异范围，文件行决定右侧代码。颜色之外保留文字标签、加减号和可访问名称。窄桌面优先压缩留白，长代码在差异区域横向滚动。

以 v4 为当前分析基线、v6 为最新提交为例，v5 和 v6 标为待确认，v1 标为初始提交。点 v4 时右侧显示 v3 → v4；点 v6 时显示 v5 → v6。顶部仍显示 v4 为当前分析基线，确认弹窗始终明确目标是 v6。确认后的三种选项默认选择「仅确认基线」，每次打开按当前服务端快照重新确认。

状态区优先提示用户可以做什么：

| 服务端事实                        | 抽屉展示与操作                                                                 |
| --------------------------------- | ------------------------------------------------------------------------------ |
| `UNINITIALIZED`，无当前源码       | 展示导入引导，使用项目允许的来源方式                                           |
| `UNINITIALIZED`，已有当前固定源码 | 展示该版本及「初始化源码基线」，保留历史结果                                   |
| `READY`                           | 按事实标记当前基线、最新提交、初始提交；同一行可具有多个标记                   |
| `BASELINE_PENDING`                | 展示基线、最新提交、待确认数量及门禁；以 `canConfirmBaseline` 决定是否允许确认 |
| `EDITING` 或 `RECOVERY_REQUIRED`  | 显示服务端原因，保留已有历史的只读查看，停用不允许的写操作                     |

## 接口与数据来源

依据 [PR #32 接口契约](https://github.com/RvPort/RvPort/blob/7a6808db27659ea3e377a2a9fd1071bb0bc92a26/backend/openspec/changes/archive/2026-12-01-add-source-git-baseline-management/api-contract.md) 和 [差异控制器](https://github.com/RvPort/RvPort/blob/7a6808db27659ea3e377a2a9fd1071bb0bc92a26/backend/src/main/java/cn/rvport/backend/source/baseline/SourceCommitDiffController.java)。下表的工作区子路径均位于 `/api/projects/{projectId}/source-workspace`。接口统一走共享请求客户端和 Cookie Session，写请求沿用 CSRF 处理。

| 接口                                                   | 请求、响应与前端行为                                                                                                                                                                                                                                                    |
| ------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 项目 `GET /overview`                                   | 读取顶层 `sourceWorkspace` 与 `currentContext.activeSourceRevision`。工作区摘要包含状态、初始/基线/最新提交、待确认数量、动作资格及可空 `analysisChain`。复用 overview 查询订阅；旧响应缺少工作区字段时说明功能暂不可用，不将其当作未初始化。                           |
| `GET /commits`                                         | 传 `cursor` 和 `limit`，跟随 `nextCursor` 读取稳定快照。返回提交、父提交、序号、来源、时间和状态标记。游标失效时重新加载首页，保留仍可读取的提交选择。                                                                                                                  |
| `GET /diff`                                            | 传完整 `baseCommit`、`targetCommit` 和可空 `cursor`。用所选提交的 `parentCommit` 对比所选提交；接口返回总数、分页和各文件的 `diffFileKey`、路径、变更类型、正文可用性。                                                                                                 |
| `GET /diff/{diffFileKey}`                              | 保持同一对提交，按需加载文件差异。消费 `lines` 中的块、行类型、旧/新行号和源码文本，并按 `nextCursor` 继续读取。区分返回完整空结果、纯路径或文件模式变化、正文不可用和仍有后续页。文件列表无完整增删行数，首次呈现省略该统计。                                          |
| 项目 `POST /sources/archive`、`POST /sources/git-sync` | 继续使用已有上传表单和 Git 同步任务。省略 `activate` 或传 `false`，由后端区分首次导入与后续候选。压缩包成功返回源码及导入结果，Git 请求成功只表示任务已接受；任务失败保留可重试入口，非快进冲突显示服务端原因。                                                         |
| `POST /initialize`                                     | 传当前固定源码的 `expectedSourceRevisionId` 与 `Idempotency-Key`。成功刷新工作区和历史；固定源码变化时刷新并让用户重新确认。                                                                                                                                            |
| `POST /baseline-confirmations`                         | 传 `expectedHeadCommit`、`expectedBaselineCommit`、`expectedWorkspaceVersion`、`afterConfirm` 与 `Idempotency-Key`。`NONE` 省略 `scanOptions`；其他模式采用后端默认扫描选项。成功返回基线确认及可空 `chainId`。409 并发冲突刷新后重新确认，模型配置错误展示服务端原因。 |
| `GET /analysis-chains/{chainId}`                       | 自动分析模式按工作区当前确认代对应的链读取扫描/报告状态及失败原因。确认基线成功和后续任务成功分别反馈。                                                                                                                                                                 |

## 状态、刷新与恢复

- 左侧按服务端 `sequence` 由新到旧分页。单轨表现登记顺序，差异比较使用服务端父提交 SHA，即使父行未加载也可直接读取。摘要短 SHA 仅用于显示，查询和缓存使用完整 SHA。
- 默认选中最新提交。分页和普通刷新保留用户仍可读取的选择。切换项目时清空选择。固定提交对和文件键是查询身份，迟到的请求结果不得覆盖新选择。
- 复用项目现有 SSE 连接处理 `source.commit.updated`、`source.baseline.updated` 和 `source.workspace.updated`。按领域失效 overview、提交首页及受影响的 readiness，保留固定历史 diff。分页游标与原快照绑定，刷新后重新分页。候选提交发布不局部改写 `activeSourceRevision`。
- 初始化与确认请求在提交期间禁用重复点击。相同请求重试沿用原幂等键。提交参数或服务端工作区快照改变时使用新键，并重新让用户核对目标。
- 展示服务端的工作区与下游门禁。待确认期间可浏览历史，新的扫描和报告生成受阻；候选提交未确认时不作为部署、构建验证或测试的输入。历史已确认版本的可用性仍由各阶段现有入口及服务端规则决定。
- 打开抽屉、选择提交与查看 diff 仅产生查询，不触发分析。主动确认且选定自动模式后，由后端创建分析链；页面通过该链展示运行结果。
