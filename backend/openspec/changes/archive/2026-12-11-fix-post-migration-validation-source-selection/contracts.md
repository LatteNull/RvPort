# 后端接口与联调契约

本文件描述本次后端实现的接口契约；实际验证状态见 verification.md。路径保持现有 API，仅扩展字段和语义；本轮不修改前端。所有读取/创建沿用项目访问权限，HISTORY 不是权限绕过入口，API 不接受 publicationOperationId、commit、路径作为可信身份。

## 1. 两类上下文

analysisContext 仍含已确认 sourceRevisionId/runtimeEnvironmentVersion。validationContext 至少提供：

| 字段 | 含义 |
|---|---|
| sourceRevisionId / commit / treeHash | 固定项目 revision、项目提交及源码树，不是运行仓库 marker |
| sourceIdentity | 服务端生成的固定源码与发布身份摘要 |
| origin | BASELINE、AI_REPAIR、MANUAL_REPAIR、AI_REVERT |
| publicationOperationId / migrationRunId / resultVersion | 可空的真实来源，不伪造历史映射 |
| mode | CURRENT 或 HISTORY |
| baselineConfirmationRequired | 仍需用户确认分析基线；不等价于不能验证 |
| canBuild / reasonCode / message / messageEn | 当前执行资格及双语说明，与已有结果的成功事实分开 |
| runtimeEnvironmentVersion / environments | 双端环境 ID、角色及实际环境配置版本 |

尚未解析出可信候选时 validationContext 的源码字段可空，reasonCode 不可空；不得以旧基线填补阻塞目标。EDITING 可返回上一个已发布目标但 canBuild=false。

## 2. 创建与读取构建

`POST /api/projects/{projectId}/builds`：

```json
{
  "buildScope": "BOTH",
  "sourceSelectionMode": "CURRENT",
  "sourceRevisionId": "<readiness.validationContext.sourceRevisionId，可省略>",
  "script": "cmake -S . -B build && cmake --build build -j2",
  "timeoutSeconds": 3600
}
```

- CURRENT 是默认值；显式 sourceRevisionId 为期望身份，不匹配返回 409 SOURCE_VALIDATION_SOURCE_MISMATCH，任务数不增加。
- 可选 `expectedValidationSourceIdentity` 用于客户端防止读取和点击之间的变化；指定时必须精确匹配，省略时仍在服务端锁内冻结一次。
- HISTORY 必须传 sourceRevisionId；仅已确认历史或完整发布的修复版本允许，当前环境仍需满足现有配置要求。编辑与恢复期间同样禁止新建或开始执行，不得用历史模式绕过工作区门禁或静默创建当前结果。
- SOURCE_ONLY 不支持待确认候选消费；保留原已确认基线选择，错误模式/范围组合返回 400。
- 可选 Idempotency-Key 的重复请求返回同一双端批次；相同键不同规范化请求返回 409。HEAD 后续变化不改变原幂等映射，重放原请求返回原批次及其陈旧事实，不产生新运行。响应每条运行提供 buildBatchId、validationContext、sourceRevisionId、环境身份、scope/mode 及部署关联。两侧 sourceIdentity 必须相同。
- `GET .../builds` 的默认当前过滤按 scope 选择对应上下文；未指定 scope 的默认当前列表分别判断 SOURCE_ONLY 与 BOTH 后合并分页，不能一律用 active revision。显式历史过滤保持原读能力。
- `GET .../builds/latest?mode=VALIDATION` 的 context.sourceRevisionId 指向修复验证源码，同时提供 analysisContext、validationContext；SOURCE_ONLY 保持原 context。STALE 结果不提供当前执行资格。
- `GET .../readiness?stageId=build` 保留 ACTIVE_SOURCE、SOURCE_ENVIRONMENT、TARGET_ENVIRONMENT 键，ACTIVE_SOURCE.referenceId 与 context.sourceRevisionId 均为验证目标，details 包含双语原因及验证身份；新增 validationContext/analysisContext。配置就绪不承诺 SSH 或构建成功。

## 3. 自动化测试

`POST /api/projects/{projectId}/tests` 保留 buildRunId、command、reportTargets 等既有字段：

```json
{
  "buildRunId": "<对应环境成功的 BOTH 构建>",
  "sourceSelectionMode": "CURRENT",
  "workingDirectory": "build",
  "command": "ctest --output-on-failure"
}
```

- sourceRevisionId 省略时继承构建，存在时仅作一致性断言；environmentId 仍不可覆盖构建环境。
- workingDirectory 缺省/空白/`.` 为实际构建部署根，相对目录锚定该根；兼容绝对路径仅接受规范化后属于同一根的路径，执行前 realpath 校验。目录不存在或逃逸明确失败，不回退默认路径。
- 后端由 buildRun 确定 source/target 角色；显式 testBatchRole 不匹配拒绝。testBatchId 首次登记固定 sourceIdentity、buildBatchId、mode 和环境身份，后续加入必须一致；重投不重复执行已完成任务。
- 响应提供实际 buildRunId/buildBatchId、sourceDeploymentId、buildRoot、sourceSelectionMode、validationContext 和 identityWarnings。sourceIdentity 位于 validationContext；workingDirectory 保持既有绝对实际执行目录语义，请求中的相对目录由后端安全解析，不要求前端重建部署路径。历史任务始终不参与当前测试 readiness。
- `automated-tests/latest`、readiness stage=test 与构建的 validationContext 一致；测试比较继承精确测试对和触发者个人模型配置，不按“最近两个成功测试”取输入。

## 4. overview、优化与 SSE

- overview.currentContext、activeSourceRevision 和 sourceWorkspace 仍表达分析基线；workflow.validationContext 明示验证对象。build/test/optimize 节点按它计算，KB/专项/report 按原分析规则。
- 新修复候选尚未确认时，推荐可继续为 assets，但 build.canStart 可为 true；message/messageEn 明示“可验证已发布修复，分析基线仍待确认”。不新增状态枚举或自动确认行为。
- 修复候选尚未建立优化轮次时 latest 返回 EMPTY 并携带 validationContext；首次构建写操作创建/复用轮次，读取不创建。历史基线轮次不能显示为候选 CURRENT。
- 比较为 EQUIVALENT 仅表示选定链验证完成；待确认基线时 nextAction 指向 assets，不能自动归档或把原基线归档认作新结果。
- 沿用项目 SSE 事件，changedFields 增加 `validationContext` 及受影响 overview/readiness/latest。发布事务提交后立即读取须一致；重连、重复事件和晚到旧任务事件不能让客户端对应的后端响应回退旧目标。

## 5. 错误语义

| HTTP / 原因码 | 中文说明 | English message |
|---|---|---|
| 409 SOURCE_VALIDATION_SOURCE_MISMATCH | 请求源码与当前修复验证版本不一致 | Requested source does not match the current validation source |
| 409 SOURCE_VALIDATION_SUPERSEDED | 验证输入已被新的提交或环境替代 | Validation input has been superseded by a new publication or environment |
| 409 SOURCE_VALIDATION_PUBLICATION_INCOMPLETE | 修复发布尚未完成，请等待恢复 | Repair publication is incomplete; recovery is required |
| 409 SOURCE_VALIDATION_BASELINE_REQUIRED | 此源码尚未确认且不是可验证的修复发布 | This source is neither a confirmed baseline nor an eligible repair publication |
| 409 SOURCE_WORKSPACE_EDITING | 源码正在编辑，暂不能新建验证 | Source editing is in progress; new validation is blocked |
| 409 TEST_BUILD_IDENTITY_MISMATCH | 测试与构建身份或批次不一致 | Test identity or batch does not match the build |
| 409 BUILD_VALIDATION_IDENTITY_UNAVAILABLE | 此构建缺少可信验证身份，请重新构建 | This build lacks a trusted validation identity; rebuild it |
| 400 TEST_WORKING_DIRECTORY_INVALID | 测试目录必须位于关联构建目录内 | Test directory must remain within the associated build directory |
| 409 VALIDATION_ARTIFACT_IN_USE | 构建产物正在使用，请稍后重试 | Build artifacts are in use; retry later |

跨项目对象沿用现有 403/404 策略，不返回受害项目 revision、commit 或发布 ID。固定身份冲突、不可用旧格式输入、路径错误不自动重试；可恢复部署故障沿用有界重试并固定原快照。错误 details 与 readiness 同时提供 message/messageEn，不暴露凭据、内部源码路径或任意脚本正文。

## 6. 联调夹具及判定矩阵

实施时在后端测试夹具中提交无真实凭据的 JSON 与接口调用说明，至少覆盖：

| 场景 | 必须观察的结果 |
|---|---|
| A 已确认，AI 发布 B 未确认 | analysis=A；validation=B；BOTH 两端实际输出 AFTER；SOURCE_ONLY 仍为 A |
| 人工发布 B | 与 AI 相同，无需伪造 migrationRunId |
| 客户端仍指定 A 的 CURRENT 构建 | 409，无任务或消息增加；改为省略或指定 B 才创建 |
| 显式 HISTORY 验证 A | 实际输出 BEFORE，mode=HISTORY，不污染当前 B |
| NO_CHANGES 或发布前失败/取消 | 不产生新身份；已有 B 仍为 B |
| 发布完成但迁移收尾失败 | 完整关联时 B 可验证；恢复未闭合时明确阻塞 |
| 发布 B 后确认同一 B | 基线改为 B，已有 B 验证保持有效 |
| 回滚向前发布 C、或再修复 D | 当前改为 C/D；B 的成功保留历史；相同 tree 不冒用旧成功 |
| 排队期间 B 被 C 替代 | B 不静默执行 C；CURRENT 启动前明确过期 |
| 同一 revision 两次构建 | 目录分离，第一轮测试不能读第二轮产物 |
| 测试未传目录、子目录、错误目录、符号链接 | 前两项实际从关联构建运行；后两项拒绝，报告回收同样受约束 |
| 同源码不同构建批次或一侧失败 | 不拼接双端成功，测试/比较不能越过前置 |
| SSE 重复、断线重连及晚到旧结果 | 重新读取的 validationContext 和状态保持一致 |

旧前端 `Build/useBuildDrawer.ts` 使用 readiness.context.sourceRevisionId，本提案为 build 领域返回验证 revision，避免仍发旧基线；其他页面直接取 overview.activeSourceRevision 或绝对测试目录时需要后续前端按此契约对接。本轮不得顺手修改这些文件。
