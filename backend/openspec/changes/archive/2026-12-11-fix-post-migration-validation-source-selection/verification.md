# 实施与验证记录

本文记录本 change 的实际实现与独立验收；历史阶段性报告不作为最终质量门禁依据。

## 隔离范围

- 后端独立 OpenSpec 根：`backend/`；分支 `dev`；起始提交 `c568fc0`。
- 起始已有根 `.gitignore` 修改和本 change 规划目录；保留 `.gitignore`，不将它计入本次实现。
- 本轮私有日志：`backend/.migration-reports/validation-source-1211/`。
- 单元容器 `rvport-validation-source-unit-1211`，镜像 `rvport-validation-source-unit:1211`，2 CPU、6 GiB、Maven 堆 1536 MiB。
- Compose 使用独立项目 `rvport-validation-source-1211`、专用网络和卷；不得使用用户部署的端口、卷、模型或 SSH 凭据。
- 不修改前端、工具、远程环境及现有用户测试容器。所有临时资源在验收后按本轮清单删除，不执行全局 prune。

## 场景到实现及证据映射

| 契约场景 | 实现/单元入口 | 独立业务验收要求 |
|---|---|---|
| 基线 A，完整修复 B 待确认 | ValidationSourceResolverTests、BuildValidationServiceTests | B 的 BOTH 输出 AFTER，SOURCE_ONLY A 输出 BEFORE |
| 人工/AI 发布、映射缺失、收尾失败及恢复 | ValidationSourceRepository、SourcePublicationService、SourceAiPublicationService | 正常发布协议和恢复后的读取，不直接伪造当前有效状态 |
| 编辑、无变化、失败、取消、确认同一 B | ValidationSourceResolverTests、SourceTaskGateTests | 工作区变化前后对比身份和执行资格 |
| 历史模式与回滚 C | ValidationRunIdentity、ValidationSourceResolverTests | 历史不成为当前成功；C 使用独立 revision/commit |
| 同一构建请求幂等、固定双端批次 | BuildValidationServiceTests、ValidationRepositoryTests | 重投不新增任务，异请求冲突，发布并发不拼接 |
| 部署内容和隔离目录 | ValidationSnapshotVerifierTests、SourceDeployExecutorTests | 真实 SSH 目录、marker、程序输出及编译产物 |
| 测试目录/报告边界与租约 | ValidationPathsTests、ValidationTestRuntimeTests、AutomatedTestHandlerTests | 相对目录、同根绝对目录、逃逸、符号链接、旧 attempt |
| 测试批次与比较 | AutomatedTestServiceTests、TestComparisonServiceTests | 两端同一构建批次和操作者；无模型也保留测试事实 |
| readiness/overview/latest/优化轮次 | StageReadinessServiceTests、ProjectWorkflowStatusServiceTests、OptimizationValidationServiceTests | 发布、确认、恢复、最新失败后领域身份一致 |
| SSE、历史读取与权限 | SourcePublicationServiceTests、TaskEventRepositoryTests、控制器/服务测试 | 提交后刷新、重复事件、重连、跨项目访问 |

## 覆盖率范围

Java 使用项目默认 `mvn -B clean verify`，JaCoCo 包括未加载的自有可执行类；唯一既有全局排除为自动生成的 `cn/rvport/backend/jooq/**`。检查整体以及本次涉及的 source.validation、source.baseline、source.deploy、buildvalidation、automatedtest/runtime、workflow、project、optimization、testcomparison、task、worker、ai.migration 等包，行和分支均至少 90%。

Python 使用现有 coverage/pytest 入口，覆盖 `src/main/resources/analysis`、`src/main/resources/bitcode`、`src/main/resources/agentruntime`、`agent-cli`，不以本轮未修改 Python 为由省略整体验收。采集起点先于测试，保留源码指纹、JaCoCo exec/XML/HTML 和 Python JSON；缺失、空报告门禁必须实际验证。

## 独立 Compose 验收（2026-12-11）

完整构建及启动命令从仓库根执行，私有 override 将端口改为 29880/29881，所有服务使用专用卷和网络：

```powershell
$env:COMPOSE_PARALLEL_LIMIT='1'
$env:COMPOSE_BAKE='false'
docker compose --env-file backend/.migration-reports/validation-source-1211/compose.env -p rvport-validation-source-1211 -f docker-compose.yml -f backend/.migration-reports/validation-source-1211/compose.override.yml build --builder rvport-local-builder
docker compose --env-file backend/.migration-reports/validation-source-1211/compose.env -p rvport-validation-source-1211 -f docker-compose.yml -f backend/.migration-reports/validation-source-1211/compose.override.yml up -d --wait
```

全部默认服务及本地 SSH 夹具正常，ai-executor 是只负责镜像准备的一次性服务，退出码 0；API、Worker、前端、PostgreSQL、Redis、RabbitMQ、MinIO 均健康。Builder 限制 2 CPU/8 GiB，并发上限 2；Compose 并行限制为 1。未触碰用户实例。SSH 夹具只在容器安装 GCC 13/sshd/CMake/Make/Bear，镜像来自本轮后端镜像；无宿主安装。

| 验收 | 实际结果和证据 |
|---|---|
| 基线 A→人工修复 B 未确认 | 正常压缩包上传、修复会话与提交 API；A 的双端输出 BEFORE，B 的双端输出 AFTER，每个构建部署根独立；acceptance-final2.log / acceptance-result.json |
| SOURCE_ONLY 与 HISTORY | 两者均编译 A 并输出 BEFORE；HISTORY 两侧自动测试成功，未影响当前 B 的资格 |
| 无变化/中止/确认/再次修复 | 编辑中阻塞，abort 恢复；NO_CHANGES 保留身份；确认 B 后身份及当前构建不变；再次发布 C 后旧 B 为 STALE、新优化轮次读取为 EMPTY |
| AI 正常发布协议与故障恢复 | ValidationSourceMigrationTests 使用真实 Git、PostgreSQL、SourceAiPublicationService.begin/checkpoint/publish；受控 Agent 结果夹具提供 BEFORE→AFTER，未伪造 HEAD/发布映射。注入 ref 更新失败→RECOVERY_REQUIRED/不可构建→恢复发布与映射→选择 AFTER。外层任务失败不抹除已闭合发布；向前回滚通过正式发布和映射生成新身份。db-tests-02.log：2/2 通过 |
| 隔离目录与旧部署 | 验收发现普通部署复用了验证专用目录，已修正 findReusable/findLatestSucceeded 排除 validation_build_run_id 非空记录；单元、真实数据库及重新运行 API 均验证通过 |
| 路径与批次边界 | 相对逃逸、环境旧根拒绝；符号链接至 /tmp 执行失败，stderr 明确 TEST_WORKING_DIRECTORY_INVALID；跨项目构建引用 404，跨构建批次拼接 409；一侧失败不能借上一批成功。advanced-boundaries2.log 通过 |
| SSE 后读取 | 从 afterEventId=0 回放包含 validationContext/overview/readiness/latest 的源码事件；随后三个接口保持同一当前身份，不依事件到达顺序回退 |
| 排队/运行中输入变化 | 只停止本轮 Worker，入队后通过正常修复 API 发布新版本；重启后两任务均 SOURCE_VALIDATION_SUPERSEDED，未改选 HEAD。运行中发布下一版本时，已执行侧正常结束为历史；仍排队侧明确失败。advanced-queue.log、advanced-restart2.log 与 redelivery-result.json |
| 重投 | 对上述终态成功/失败消息各重复投递两次，status/startedAt/finishedAt/errorCode/retryCount 不变；redelivery.log：REDELIVERY_PASS |
| 比较与优化 | 当前修复版本输出 FINAL，两侧测试成功，真实 OpenCode CLI 调用独立网络内的模拟模型并生成 DIFFERENT_BLOCKING 比较；优化轮次 CURRENT、仍未完成，不伪造等价成功。comparison.log / comparison-result.json |
| 无模型与历史下载 | 未绑定模型时两侧测试仍保存成功及 comparisonUnavailableCode；后续绑定模型不改旧测试事实。A/B/HISTORY 的旧构建 stdout 可下载，分别含 BEFORE/AFTER/BEFORE；history2.log 通过 |
| 旧记录升级 | 随机独立数据库先运行至 0143，插入旧构建/部署后运行 0144 两次；原路径、任务输入保留，新增身份为空；真实租约冲突、到期接替、旧 attempt 不释放新租约通过；数据库结束后删除 |
| 最终源码复验 | `compose-build-final4.log` 完整构建全部默认服务，`compose-up-final4.log` 一次 up -d --wait 全部健康；`final-smoke.log` 在最终后端镜像再次完成真实 FINAL 输出的双端构建、固定目录测试与日志比较，FINAL_SOURCE_BUILD_TEST_COMPARISON_PASS；`final-smoke-result.json` 保存实际对象，接口身份一致 |

边界：双端 SSH 均为本地 x86_64 容器，目标角色标记为 TARGET_RISCV 用于验证流程关联；不宣称完成真实 RISC-V 编译、硬件运行或性能验证。AI 发布覆盖真实后端发布协议和固定源码，Agent 迁移输出使用受控夹具；比较链使用真实 CLI 加本地确定性模型，不调用真实模型服务。发布前异常/取消、环境替代、权限、历史在途任务及 SSE 断线/重复的其它分支由默认独立单元覆盖。

## 最终单元与覆盖率

最终源码使用 `rvport-validation-source-unit:final4` 的默认入口执行，未设置测试筛选器：**2871 项、0 失败、0 错误、20 跳过，BUILD SUCCESS**。20 项均为显式环境开关控制的数据库集成用例；其中本次新增 `ValidationSourceMigrationTests` 的 2 项另行连接独立数据库启用并通过，剩余 18 项既有可选数据库测试不宣称本轮默认运行。完整 Python **332 项通过**。

收尾补充了实际 SSH 边界的环境版本校验：构建在部署后再次核对冻结的单环境版本，测试执行与报告回收将该版本传入 SSH；项目绑定版本不冒充单环境版本。环境已变化为不可重试的终态错误。定向 36 项通过后重新构建最终单元镜像、完整执行单元及 Compose。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| Java 整体 | 96.63% | 91.92% |
| source.validation | 98.25% | 94.71% |
| source.baseline | 98.27% | 91.05% |
| source.deploy | 96.19% | 92.15% |
| buildvalidation | 96.71% | 91.63% |
| automatedtest | 99.35% | 90.79% |
| automatedtest.runtime | 99.51% | 93.52% |
| workflow | 97.38% | 93.02% |
| project | 98.70% | 94.22% |
| optimization | 98.93% | 94.61% |
| testcomparison | 95.67% | 92.36% |
| ai.migration | 95.33% | 91.12% |
| task | 97.91% | 93.38% |
| worker | 96.88% | 93.51% |
| Python 整体 | 98.15% | 96.16% |

门禁还逐一核对所有 Java 包及 Python 自有文件，全部达到 90%；未缩小统计范围。Java 仅排除生成的 jOOQ，Python 排除第三方 node_modules。最终源码/测试指纹为 `d31fa0cb12e669eb3b982a3a9ea86d48d373fdc3ef33a7cc3e501ad9caf6b9cf`，采集起点先于完整单元。核验实际 JaCoCo session、exec/XML/HTML、编译类与源码清单、Surefire 及 Python JSON；分别删除和清空 XML 后门禁均退出 1，恢复原报告后通过。

实际执行命令（仓库根；Dockerfile 私有副本与 backend/Dockerfile 字节一致，仅私有 dockerignore 排除本地日志/报告）：

```powershell
docker buildx build --builder rvport-local-builder --load --target unit-test --build-arg MAVEN_OPTS=-Xmx1536m -t rvport-validation-source-unit:final4 -f backend/.migration-reports/validation-source-1211/Dockerfile .
docker run --rm --name rvport-validation-source-receipt-1211 --cpus=1 --memory=512m -v rvport-validation-source-evidence-1211:/evidence rvport-validation-source-unit:final4 python3 src/main/resources/analysis/coverage_gate.py start --receipt /evidence/start.json
docker run --name rvport-validation-source-final4-1211 --cpus=2 --memory=6g -e MAVEN_OPTS=-Xmx1536m -v rvport-validation-source-evidence-1211:/evidence rvport-validation-source-unit:final4
```

默认 CMD 为 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify`。Python 使用同一最终镜像的独立容器，真实数据库测试执行后导出其 XML，再用默认单元容器的原始 target 覆盖验收容器 target 来核验，未混合筛选测试的 JaCoCo 数据：

```powershell
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-validation-source-python-1211 python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-validation-source-python-1211 python3 -m coverage json -o /evidence/python.json
docker exec rvport-validation-source-python-1211 python3 src/test/fixtures/check_python_coverage.py /evidence/python.json
docker exec rvport-validation-source-python-1211 python3 src/main/resources/analysis/coverage_gate.py verify --receipt /evidence/start.json --python-json /evidence/python.json
docker exec rvport-validation-source-python-1211 python3 /tmp/check-report-gates.py
```

最终报告在 `.migration-reports/validation-source-1211/`：`unit-final4.log`、`target-final4/surefire-reports/`、`target-final4/site/jacoco/index.html`、`target-final4/jacoco.exec`、`python-final4.log/json`、`coverage-final4.json`、`receipt-final4.json`、`report-gates-final4.json`、`db-tests-final4.log/xml`。镜像及默认入口/资源限制在 `final-unit-image.txt`、`final-unit-config.txt`。实际凭据、会话和运行日志不纳入公开源码。

最终 unit-test 镜像 ID：`sha256:ed78888f5916b24570d60f66718c334b5e09b5c15222c0d8fb4115320a88d6a9`。最终后端镜像 ID：`sha256:e1c7177a7a0ab2074d25bc688036e84236cc4799c3988a6b9d2f1bdcab2acdf7`。其余默认服务镜像在 `compose-images-final4.txt`；默认服务健康和启动日志在 `compose-health-final4.json`、`api-final4.log`、`worker-final4.log`。

## 清理与最终范围

验收后先导出所有报告，再删除本轮 7 个独立辅助/单元容器，对专用 Compose 项目执行 `down --volumes --remove-orphans`，删除额外的 evidence/target 两个专用卷，以及按本轮镜像清单核对的标签和无引用镜像。未执行全局 prune，保留原有 builder、共享基础镜像及用户部署。

`cleanup-inventory.txt` 和 `cleanup.log` 保留清理对象及结果；`cleanup-check.json` 证明本轮前缀的容器、网络、卷、镜像均为空，起始用户容器 ID 全部仍存在。`initial-containers.txt` 与 `final-containers.txt` 可核对实例未替换。全部实现、测试、契约和 change 文档位于 backend；保留起始已有根 `.gitignore` 改动，未修改前端、工具、远程环境或用户测试部署。分支仍为 dev；未 sync、archive、commit 或 push。

OpenSpec 严格验证通过，七个能力规格及 44 项任务均完成。以上为实现验收阶段记录。

## 规范同步与归档（2026-12-11）

经用户授权，已将七个能力的增量要求同步到后端主规范：新增 12 条要求、更新 18 条要求，保留 40 条未涉及的原有要求。同步后执行 `openspec validate --specs --strict --no-interactive`，54 项全部通过；当前 change 严格校验通过。

在 backend 目录执行 `openspec archive fix-post-migration-validation-source-selection --skip-specs --yes`，归档至 `openspec/changes/archive/2026-12-11-fix-post-migration-validation-source-selection/`，并更新对接文档的契约链接。本阶段仅同步规范及归档文档，不重复运行代码测试；上述实现验收结果保持原始记录。OpenSpec 流程结束，尚未 commit 或 push。

## 同步 upstream/dev 后的合并验证（2026-12-11）

按用户要求，在 dev 快进至 `22d6edb`，恢复本地未提交内容。唯一文本冲突位于 Liquibase 主清单：保留上游 `0144-ai-migration-verify.sql`、`0145-verify-repair-kind.sql` 及本地 `0144-validation-source-identity.sql`。后者已在本地部署执行，因此不改名、不改 changeset 身份或已执行 SQL；完整主清单控制执行顺序。真实数据库测试验证了先应用上游再应用本地，以及本地迁移已执行后升级完整清单两种顺序，原校验和保持不变，重复更新无副作用。

用户再次明确两套验证的边界：`AI_MIGRATION_VERIFY` 是 AI 迁移内部工作流，平台的 `BUILD_VALIDATION → AUTOMATED_TEST` 独立维护构建批次、部署目录和成功条件。合并衔接仅让完整发布的 `VERIFY_REPAIR` 成为平台可选择的源码；校验发布、项目、验证运行及任务关联，不将内部验证成功转换为平台构建成功，不复用内部验证产物，不改变手动基线确认。

本轮实际验证：

- 通过 Docker `unit-test` 默认入口执行完整 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify`：3030 项，0 失败、0 错误、22 项条件跳过。JaCoCo 整体行/分支为 96.4588% / 91.7743%；受影响模块全部不低于 90%，其中 source.validation 为 98.2759% / 94.8113%、source.baseline 为 98.1714% / 90.8322%、ai.migration 为 94.0851% / 90.1389%。统计包含未加载的自有 Java 类，排除自动生成 jOOQ；本轮未修改 Python 或工具源码，未重新声明其覆盖率。
- 在专用 PostgreSQL 容器和网络中启用 `RVPORT_VALIDATION_DB_TEST=true`、`RVPORT_MIGRATION_TEST_ENABLED=true`，执行 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository -Dtest=ValidationSourceMigrationTests,LiquibaseMigrationTests test`：4/4 通过，包含真实 Git 发布、恢复、回滚及验证修复发布后的源码选择；其余 18 项条件测试未在本轮启用。
- 从仓库根执行独立环境的完整 `docker compose ... build` 及一次 `docker compose ... up -d --wait --wait-timeout 180`：默认服务健康，执行器自检退出码 0。API health 为 UP，前端代理 CSRF 接口 HTTP 200，Worker 心跳 ONLINE 且新鲜，API/Worker 日志无 ERROR 或异常堆栈。
- 后端 `openspec validate --specs --strict --no-interactive`：54 项通过；无未解决的 Git 冲突。

本轮私有证据位于 `backend/.migration-reports/upstream-merge-1211/`（相对仓库根）：`unit.log`、`jacoco/`、`surefire-reports/`、`coverage-summary.json`、`db-tests.log`、`db-surefire-reports/`、`compose-build.log`、`compose-up.log`、`health.json`、`worker-migrations.txt`、`spec-validation.log`、`cleanup.log` 和 `cleanup-check.json`。其中 Compose 命令使用该目录的 `compose.env` 与 `compose.override.yml`；Dockerfile 私有副本只配套排除本地日志和运行数据的 dockerignore，未修改项目 Dockerfile。仅使用独立本地资源，未更新用户测试容器；同步前 stash 继续保留，未 commit 或 push。
