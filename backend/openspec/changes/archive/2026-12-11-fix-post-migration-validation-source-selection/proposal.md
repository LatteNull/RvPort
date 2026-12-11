## Why

AI 或人工修复发布只推进项目 HEAD，不自动确认分析基线；当前构建验证默认选择 active revision，门禁又拒绝尚未确认的修复 revision，可能继续验证迁移前代码。自动化测试虽然关联构建记录，实际工作目录却由请求决定，无法保证默认执行入口指向该次构建的产物。

## What Changes

- 分离分析基线与修复验证上下文：扫描、报告和前置 SOURCE_ONLY 继续使用既有基线语义；后续 BOTH 构建默认选择当前已完整发布、可信且不可变的修复源码，没有修复候选时使用已确认基线。
- 使用同一解析器统一创建、Worker 执行、readiness、overview、列表和 latest；冻结源码 revision、项目 commit/tree、发布身份及环境身份，禁止任务执行时重新选取最新源码。
- **BREAKING**：当前验证请求显式指定旧基线时不再静默执行；返回版本不匹配及双语说明。历史验证需显式选择 HISTORY，不得充当当前验证结果。前端本轮不改，只提供契约及联调夹具。
- 按构建运行隔离后续验证的部署目录，绑定固定源码快照和实际部署；测试默认继承所关联成功构建的部署根，只允许受控相对子目录，拒绝路径逃逸和跨构建目录。
- 明确无变更、发布前失败/取消、发布后收尾失败、恢复、多次修复、导入候选及向前回滚的选择与失效规则；基线确认不自动重跑或改写验证记录。
- 保留构建→测试→比较顺序、迁移输入规则、个人模型配置和历史审计；优化闭环按修复验证身份聚合，禁止旧成功结果冒充当前修复通过。
- 补齐项目级 SSE 刷新、权限/幂等/并发、默认 Docker 单元测试、整体与受影响模块至少 90% 行/分支覆盖率及完整独立本地 Compose 验收。

## Capabilities

### New Capabilities

- `post-migration-validation-context`：分析与验证双上下文、可信候选选择、固定执行身份、历史模式及失败/恢复/回滚边界。

### Modified Capabilities

- `build-validation-runtime`：后续构建的默认源码选择、批次身份、列表/latest/readiness 与历史显式入口。
- `source-deploy-runtime`：后续验证按构建运行隔离部署及身份校验，保留 source-only 与历史部署行为。
- `automated-test-runtime`：继承成功构建和部署目录、测试批次配对及验证上下文读取。
- `source-repair-publication`：发布、恢复、回滚和确认后的验证上下文刷新事件。
- `workflow-mainline-recommendation`：分析与验证节点分别计算有效性；推荐与执行资格不互相替代。
- `optimization-cycle-runtime`：修复版本的构建、测试、比较聚合与历史失效。

## Impact

- 仅 `backend` 独立 OpenSpec 根及后端实现；不修改前端、工具源码、远程或当前用户测试环境。保持当前 `dev`，本阶段仅写本 change 规划文档。
- 预计涉及 `source/baseline`、`source/deploy`、`buildvalidation`、`automatedtest`、`workflow`、`project`、`optimization` 与测试比较输入关联；新增数据库迁移保存验证身份和隔离部署归属，旧运行只读不伪造新字段。
- 复用现有项目发布、固定 revision、任务/attempt fencing、SSE 与 SSH 执行能力；不新增 Compose 基础设施或模型调用，不自动确认基线，不改变 AI 迁移条目输入规则。
- 后端契约详见本 change 的 `contracts.md`；验证矩阵和资源清理纳入 `tasks.md`。
