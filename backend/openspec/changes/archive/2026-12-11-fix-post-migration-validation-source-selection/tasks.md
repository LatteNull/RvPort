## 1. 范围与回归夹具

- [x] 1.1 确认 backend 独立根、当前 dev/源码 tree 和用户已有改动，登记本轮专用容器、网络、卷、端口与受影响模块，不修改其他根或用户部署。
- [x] 1.2 固定当前错误回归：基线 A、完整发布 B 未确认，默认构建仍选 A/显式 B 被拒；测试目录与成功构建目录不一致。用有意义的单元断言锁定问题。
- [x] 1.3 建立 contracts.md 场景到规格/测试/验收的映射，列出 Java 及后端自有 Python 覆盖率范围与既有合理排除项。

## 2. 数据与验证上下文

- [x] 2.1 增加运行验证快照、CURRENT/HISTORY、部署归属及必要索引/唯一约束的追加迁移，覆盖空库和旧记录升级；不按当前 HEAD 回填历史身份。
- [x] 2.2 实现 ValidationSourceResolver/固定快照，校验 revision、commit/tree、发布操作、人工会话及 AI 映射，覆盖跨项目、缺失、篡改、未闭合发布。
- [x] 2.3 实现 READY、完整修复候选、待确认导入、EDITING、RECOVERY_REQUIRED 状态表，区分读取事实与新建/执行资格；保持 SOURCE_ONLY 和分析基线语义。
- [x] 2.4 实现 NO_CHANGES、发布前失败/取消、发布后收尾失败、恢复、向前回滚及仅运行视图回滚选择，覆盖已有候选不丢失和相同 tree 不冒用身份。
- [x] 2.5 实现同一修复确认前后 sourceIdentity 稳定、后续版本/环境替代失效；补齐整体解析器正常、边界及异常单元。

## 3. 构建入口与任务冻结

- [x] 3.1 扩展 BOTH 创建 CURRENT/HISTORY 和可选期望身份，默认解析修复目标，显式旧基线冲突拒绝；历史范围权限校验、SOURCE_ONLY 原语义及异常无副作用单元。
- [x] 3.2 在项目锁事务内一次冻结双端源码/环境/buildBatchId，保存快照并返回新字段；覆盖并发发布/确认、原子失败和可选 Idempotency-Key 重投/冲突。
- [x] 3.3 调整 SourceTaskGate：合法 BOTH 内部候选部署/构建/测试允许，公共部署不放宽；CURRENT 与 HISTORY 的冻结和执行校验不共用旧 confirmedForValidation 单一判断。
- [x] 3.4 Worker 领取、重试和恢复固定原输入，排队后被替代明确终止、运行中被替代保留历史；永久身份错误不重试，重复终态不再执行，覆盖 attempt fencing。
- [x] 3.5 处理旧格式 QUEUED/RUNNING 与旧成功记录：不静默选新源码，缺少可信身份/隔离目录不得支撑新测试，保留历史读取和下载；补齐默认独立单元。

## 4. 固定源码部署与产物隔离

- [x] 4.1 为新 BOTH 生成按 buildRun 隔离的目录，保存部署归属与 marker；打包固定快照并验证内容，保留 SOURCE_ONLY/历史路径。
- [x] 4.2 限定部署复用为同 buildRun、源码、环境和可信 marker，覆盖同 revision 不同构建、错误引用、重试及成功终态不覆盖。
- [x] 4.3 将 bitcode/compile database/构建事实绑定实际 revision、部署和构建输入；验证候选产物不能被旧分析基线误用，不修改工具协议或编译策略。
- [x] 4.4 增加产物使用租约及有界清理规则，覆盖测试使用中拒绝重写、超时/取消释放、旧 attempt 不释放新租约及路径安全；补齐部署单元。

## 5. 自动化测试与比较

- [x] 5.1 测试继承成功构建的验证快照、环境、deployment、buildBatch 和角色，CURRENT/HISTORY 与可选 revision 只作一致性校验；跨项目/跨版本/旧身份明确拒绝。
- [x] 5.2 实现缺省目录、相对子目录、同根绝对路径兼容转换，执行前 realpath 和存在性校验；拒绝逃逸/符号链接，不回退环境默认目录，报告回收同根。
- [x] 5.3 固定 testBatch 的 sourceIdentity、buildBatch、模式、角色和触发者；禁止不同批次拼接，两端成功构建才满足当前测试前置，重投不重复执行。
- [x] 5.4 比较自动派生继承精确测试对、验证模式和原触发者个人配置；缺失模型仍保存测试事实，失败测试比较不伪造优化完成。
- [x] 5.5 补齐测试路径、产物使用并发、环境变化、身份不符、缺少部署、取消/超时、历史模式及比较关联的有效单元断言。

## 6. 读取、工作流与 SSE

- [x] 6.1 接入构建列表/detail/latest 的范围化当前过滤和批次选择，保持分页/total/权限/脚本回填，补齐 analysisContext、validationContext 和旧身份提示。
- [x] 6.2 接入 build/test readiness 和测试列表/latest，保留 prerequisite 键，确保 build.context.sourceRevisionId 为验证目标；最新失败不回退成功、双端不拼接。
- [x] 6.3 接入 overview build/test/optimize 投影和独立 canStart，保留分析节点、迁移输入及 assets 推荐规则，明确待确认但可验证与编辑/恢复阻塞的双语说明。
- [x] 6.4 接入优化轮次写事务创建/复用、验证上下文 latest 与完整关联链；确认同一候选不重复创建、GET 不写库、未确认不得自动归档或借旧归档驱动完成。
- [x] 6.5 接入发布、恢复、确认、回滚的项目 SSE 刷新字段；补齐事务提交后读取、重复事件、断线重连、旧事件晚到及权限一致性单元。

## 7. 契约与联调材料

- [x] 7.1 更新后端接口文档及双语原因，明确 CURRENT/HISTORY、领域 context、路径和新旧记录边界，保证字段与 contracts.md 一致。
- [x] 7.2 提供后端静态 JSON/调用夹具，覆盖 A/B/C、多次修复、无变更、失败、恢复、历史模式、并发和最新失败；不修改前端实现。
- [x] 7.3 写明旧前端 active revision/绝对路径覆盖风险及正确消费方式，说明默认目录绑定不等于任意脚本沙箱，不夸大运行保证。
- [x] 7.4 执行严格 OpenSpec、契约与修改范围检查；逐项检查旧规格场景保留，新增错误码、任务重试分类和消息双语齐全。

## 8. Docker 单元与覆盖率

- [x] 8.1 对最终候选构建独立 unit-test 镜像，使用默认完整 `mvn -B clean verify`，按 2 CPU/6 GiB、MAVEN_OPTS=-Xmx1536m 约束运行，保留源码 tree/指纹与镜像 ID。
- [x] 8.2 执行完整后端自有 Python 单元及覆盖率门禁，包含未加载源码；即使未修改 Python 也保留整体门禁证据，不以选择性用例代替默认独立 Java 单元。
- [x] 8.3 验证 Java/Python 整体及本次受影响模块行/分支各至少 90%，列明 source/baseline、source/deploy、buildvalidation、automatedtest、workflow/project、optimization/testcomparison 的实际统计范围；不足补有效测试，不缩小范围。
- [x] 8.4 核验当前 JaCoCo exec/XML/HTML、Python 报告和采集起点/源码指纹，演练缺失/空报告门禁，导出测试数、跳过原因及覆盖率；未达标不勾选完成。

## 9. 完整独立本地 Compose 验收

- [x] 9.1 准备专用 env/override、账号、网络/卷/端口及本地 SSH 双端夹具，确认无现有部署 DB/卷、真实 SSH/模型引用；构建与安装只在 Docker。
- [x] 9.2 从仓库根限资源串行完整构建全部默认 Compose 服务，再一次 `docker compose up -d --wait`；记录健康状态、启动日志和实际命令。
- [x] 9.3 经正常项目发布协议准备 AI/人工 A→B，先有 A 旧成功构建，B 未确认直接 BOTH 构建和测试，实际输出 AFTER；SOURCE_ONLY 与 HISTORY A 输出 BEFORE，核对真实内容、commit、部署和产物。
- [x] 9.4 验证无变化、发布前失败/取消、发布后收尾失败、恢复、确认同一 B、向前回滚 C、仅视图回滚和再次修复；覆盖 SSE 后 overview/readiness/latest 同一身份。
- [x] 9.5 验证排队/执行期间输入变化、Worker 重启/重投、幂等键、同源码不同构建目录、错误测试路径/符号链接、跨批次/越权及一端失败；不能只检查数据库 ID。
- [x] 9.6 验证构建→测试→比较/优化代表性完整链、旧历史查询下载不变、缺少模型不阻断测试、旧记录升级/在途策略和接口夹具；记录未覆盖的真实异构运行边界。

## 10. 交付与清理

- [x] 10.1 汇总实际测试/覆盖率/Compose 命令、结果、报告位置、源码指纹、镜像和已知限制，核对 7 个能力规格与全部场景证据。
- [x] 10.2 清理本轮临时容器、网络、数据卷和无用镜像，保留清理清单；不全局 prune，不删除或替换用户测试资源。
- [x] 10.3 最终检查仅后端变更、保持 dev、未修改前端/工具/远程/用户环境；仅所有质量验收通过后标记任务完成并提示下一阶段，不自动 sync/archive/commit/push。

## 验收入口

从仓库根构建 `docker build --target unit-test -t rvport-validation-source-unit:local -f backend/Dockerfile .`。独立单元容器使用默认入口，不覆盖为仅指定测试；执行 `mvn -B clean verify` 的实际环境遵循 Dockerfile 和现有 Maven 缓存约定。Python 及采集门禁沿用 `src/main/resources/analysis/coverage_gate.py start/verify` 和 `src/test/fixtures/README.md`，先记录采集起点再执行，不能事后伪造凭据。

Compose override/环境文件与报告置于 backend 私有 `.migration-reports/`，不纳入公开源码；完整构建和 `up -d --wait` 必须从仓库根对同一独立项目执行。此处是计划入口，实施阶段必须记录实际执行命令及结果，不能以模板代替验收。
