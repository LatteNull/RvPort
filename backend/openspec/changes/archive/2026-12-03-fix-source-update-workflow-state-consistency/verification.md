# 实施与验证记录

日期：2026-12-03。命令工作目录为仓库根，OpenSpec 根为 `backend`。保持 `dev`，本 change 只修改后端，未提交或推送。工作区既有 Codex change 和其他文档均保留。下述证据根目录为被忽略的 `.migration-reports/source-workflow/`；日志、测试数据和凭据不提交公开源码。

## 实现与回归

统一非 READY 源码门禁、报告当前身份、迁移与项目基线/报告/投影的关联，以及既有主线推荐。历史任务、报告、固定源码与 diff 不被重写；自身 EDITING 只在实际 attempt、有效会话和固定输入匹配时保留 RUNNING。overview 改用轻量来源身份查询。

独立容器以 HEAD 的旧 SourceWorkflowGate 运行新增回归：2 项失败，预期 PENDING、实际 DONE/RUNNING；恢复当前类后通过，宿主未回退。证据：`regression-before.log`、`targeted-third.log`、`actor-targeted.log`。F01–F13 夹具在 `src/test/resources/source-workflow-cases.json`，需求映射与前端限制见 `docs/source-update-workflow-state-consistency.zh-CN.md`。

## 默认单元测试与覆盖率

当前单测镜像 `rvport-source-workflow-unit:current`，ID `3ae1888f07aa5da665c4660db641c3d8d1322c9e7a0e4ce9139788b80e20458d`。构建期间发现新增数据库夹具使用不存在的 KB created_at 列，修正为 finished_at；clean verify 前已同步修正的测试文件。实际受测源码与宿主指纹一致：`9b0cd9e83596d59f1b3c7e7e95bea357a80e4f8dcd91a810c85b1bceb10ff267`。期间既有 Codex change 的 8 个文件发生外部更新，全部保留，对当前完整源码重新运行测试；早期 verified 报告不作为交付依据。

实际命令如下，测试容器限制 6GiB、2CPU，Java Xmx1536m、ActiveProcessorCount=2：

```powershell
$env:GOMEMLIMIT='512MiB'; $env:GOGC='50'
docker buildx build --builder rvport-local-builder --target unit-test --load -t rvport-source-workflow-unit:current --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -f backend/Dockerfile .
docker exec rvport-source-workflow-final-unit python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-receipt.json
docker exec rvport-source-workflow-final-unit mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec rvport-source-workflow-final-unit python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-source-workflow-final-unit python3 -m coverage json -o /tmp/python-production.json
docker exec rvport-source-workflow-final-unit python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-receipt.json --python-json /tmp/python-production.json
```

Java：2,668 项，失败 0、错误 0，其中 17 项环境开关控制的数据库验收在默认单测中跳过；本轮另行执行下述 3 项相关数据库验收，不计入默认覆盖率。Python：274 项通过。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| Java 整体 | 96.5198% | 91.6710% |
| project | 98.6817% | 94.6768% |
| source.baseline | 98.2891% | 90.9769% |
| ai.migration | 96.0380% | 90.9804% |
| report.review | 94.4261% | 91.3775% |
| Python 自有生产代码整体 | 98.2238% | 96.3612% |

JaCoCo 纳入 1,046 个类，包括未加载自有可执行代码，只排除 jOOQ 自动生成代码。Python 纳入 analysis、bitcode、agentruntime、agent-cli 的自有源码，排除第三方 node_modules。没有缩小范围或降低门槛。实际 agent 会话、exec/XML/HTML、非零测试数与来源时效通过门禁；13 项缺失、空白、过期报告及 Surefire 缺失负向实验全部被拒绝，恢复原报告后再次通过。

证据：`unit-build-current-windows.log`、`unit-current.log`、`python-current.log`、`coverage-current.json`、`current-unit-reports/`、`current-coverage/`、`current-jacoco.exec`、`current-python.json`、`current-receipt.json`、`current-gate-negatives.json`、`current-host-fingerprint.txt`。

## 独立 Compose 与执行器

专用项目 `rvport-source-workflow-acceptance`、数据库 `workflow_acceptance`、网络/卷/镜像标签/测试账号；无宿主端口映射。动态执行器使用内部网络 `rvport-source-workflow-executor`、专用工作目录和本地可控模型，不访问真实模型或 SSH。隔离检查为 `isolation-check.json`，凭据不导出。

首次 Windows 镜像导出遇到 VirtualAlloc errno=1455，Kiri 桥接因分页文件不足无法创建线程而退出。两次失败保留在 `compose-build.log`、`compose-build-current.log`，不计为成功。用户明确授权恢复 Kiri；引擎恢复使原用户服务重新启动，容器 ID、应用镜像和数据卷保持原样，未部署更新到用户测试环境。随后使用独立 Linux 构建客户端避开大镜像跨 Windows 桥接，未修改系统分页文件或共享 Docker 配置。

从仓库根顺序完整构建并一次启动全部默认服务：

```powershell
docker exec rvport-source-workflow-linux-cli docker compose --parallel 1 --env-file .migration-reports/source-workflow/compose.env -f docker-compose.yml -f .migration-reports/source-workflow/compose.override.yml build --builder rvport-local-builder
docker compose --parallel 1 --env-file .migration-reports/source-workflow/compose.env -f docker-compose.yml -f .migration-reports/source-workflow/compose.override.yml up -d --wait --wait-timeout 180
```

构建与启动通过，7 个默认服务运行；配置容器健康检查的服务 healthy，Worker 通过持续心跳和实际消费验证。后端镜像 ID `d25c2a64cc2f7b8cc8c8226e25887b99ca017a2558934e7e9714af8ebea9243e`。日志：`compose-build-linux.log`、`compose-up.log`、`compose-final-health.log`、`worker-final-health.log`。

| 场景 | 实际结果与证据 |
|---|---|
| 初始化、KB、普通报告、AI 发布 | 通过。提交后 8 个节点按门禁变为 PENDING，任务仍成功，历史报告/diff可读；`http-flow.log` |
| 人工保存、幂等、三种确认 | 通过。人工追加候选，相同幂等键不重复提交；NONE、KB_STANDARD、KB_AI_ENHANCED 及操作者继承通过；`http-flow.log` |
| 四类 latest/readiness/overview | 待确认时历史结果 STALE、工作区 BASELINE_PENDING、新任务不可执行；`latest-readiness-check.log`、`workflow-latest-readiness.json` |
| 无变化、放弃编辑 | NO_CHANGES 不创建项目提交，abort 恢复原基线；`extra-flow.log` |
| 并发、SSE | 31 个完整快照无混合状态；提交/确认、断线游标、重复与乱序后的权威重读通过；`extra-flow.log`、`sse-reconnect.log` |
| 自身 EDITING | 实际执行中采集 OWN_EDITING/RUNNING，其余节点受阻；`workflow-F06-own-editing.json` |
| 取消、中断恢复 | 真实取消返回 CANCELLED、READY、head 不变；精确杀死本次独立执行器后自动重试恢复局部证据，最终只发布一次；`executor-cancel-result.log`、`executor-retry-result.log` |
| 回滚 | 软回滚不改项目 head，硬回滚为前向项目提交，旧 diff 保留，幂等重放不重复；确认后第五来源有效；`rollback-flow.log` |
| 报告语义 | 非 KB 合法 PARTIAL、未确认、非空确认、需重新确认、有效空清单、同源码换报告与历史只读均通过；`report-states-final.log` |
| 权限 | 12 项普通用户/管理员/跨项目及伪造身份检查通过；`permission-flow.log` |
| 恢复状态 | 独立夹具注入 RECOVERY_REQUIRED，assets BLOCKED、其他受影响节点 PENDING/不可执行，然后恢复；这是状态注入，不冒充磁盘故障恢复；`edge-recovery.log`、`edge-ready.log` |

marker、合法部分成功、发布恢复和失败映射另由默认单元测试及数据库验收覆盖；真实 Compose 侧覆盖 NO_CHANGES、取消、执行器中断重试和回滚。受控模型验证协议与状态，不声称验证真实模型迁移正确率。保留既有迁移输入规则及构建/自动化测试顺序。

HTTP 入口均使用 `docker exec rvport-source-workflow-client python3 /tmp/<脚本>` 执行，实际脚本及 stdout 保留在证据目录。快照归档为 `compose-evidence.tar`，新增 latest 对照单独导出。执行器验证无项目 .git、Docker socket、其他项目或数据库主凭据挂载，固定输入只读。

## 数据库与大报告性能

独立数据库验收通过环境开关启用 SourceWorkflowQueryDatabaseTests、SourceBaselineLargeQueryTests、SourceBaselineMigrationTests：

```powershell
docker exec -e RVPORT_SOURCE_BASELINE_DB_TEST=true rvport-source-workflow-dbtest mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' '-Dtest=SourceWorkflowQueryDatabaseTests,SourceBaselineLargeQueryTests,SourceBaselineMigrationTests' test
docker exec rvport-source-workflow-dbtest mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' '-Dtest=SourceWorkflowQueryDatabaseTests' test
```

首次后两项通过，新增身份夹具列名错误修正后单独重跑通过。验证了最近匹配运行、11 类冻结身份缺失/不匹配、租约/attempt/handle/草稿失效。`database-tests.log` 保留初始失败，`database-identity-retry.log` 与 `database-test-reports/` 为修正后证据。

既有 SourceBaselineMigrationTests 留下模拟路径的 ACTIVE 会话和 REGISTERED 发布，引发恢复调度告警。核实项目名 baseline-migration 和精确 ID 后，仅将这两条本次夹具改为 ABORTED；业务项目未修改。`synthetic-fixture-cleanup.log` 记录两行更新，清理后 Worker 持续心跳、无新恢复告警。

大报告实际有 828 条复核项，输入证据 63,324,876 字节，manifest 195,949,422 字节。初始隔离 API Xmx1g 在创建报告解析大 JSON 时 OOM；仅将验收 API 改为容器 4GiB/Xmx3072m 后生成成功（38.022 秒）。保留这一内存限制，不声称本轮修复了大报告创建的内存使用；用户环境未调整。

| overview 规模 | 样本 | 中位耗时 | 最大耗时 | 响应字节 |
|---|---:|---:|---:|---:|
| 小报告 | 12 | 73.63ms | 99.98ms | 8,389 |
| 828 项大报告 | 12 | 96.08ms | 126.79ms | 6,523 |

隔离 pg_stat_statements 对照，两组均为 33 种重复 SELECT、1,284 次，即每次 overview 107 次重复 SELECT。口径筛选调用次数为样本数整数倍的请求查询，排除后台调度，不声称系统总 SQL 只有这些。查询量不随条目增加，无逐项 N+1，未读取 manifest、displayEvidence、完整复核正文或 diff。107 次仍有优化空间，本轮不扩大仓储重构。

证据：`large-api-memory.log`、`large-report-size-final.log`、`overview-perf-small.log`、`overview-perf-large.log`、`queries-small.csv`、`queries-large.csv`。一次手工测量 SQL 将巨大 manifest 与条目 join/group 造成缓慢，已精确取消并改为标量 count；不是产品接口 SQL。

## 最终范围与交接

前端和工具源码未修改。前端生产构建随 Compose 通过，独立 lint、typecheck 已通过，普通单测也已完成：235 个测试文件、1,632 项通过（frontend-tests.log）；实际命令为容器内 pnpm lint、pnpm typecheck、pnpm test -- --maxWorkers=2，沿用前端覆盖率例外。后端返回准确状态与双语原因，前端合并迁移节点及固定“按需修复”文案仍需按契约接入，不承诺后端替换硬编码文字。

无数据库结构迁移、历史重算或用户环境部署。授权恢复 Kiri 导致用户服务重新启动，但未更换其容器、应用镜像或数据。仅清理本次独立资源并保留证据；最终检查通过才勾选全部任务并提示 sync/archive，不自动归档或提交。


## 用户请求暂时搁置（历史记录，现已恢复并完成收尾）

用户在收尾阶段要求暂停。后端实现、默认单测、覆盖率和核心独立 Compose 验收已通过，任务保留 33/35；最终交付整理与复核尚未全部完成，不视为可归档。已启动的专用 Compose 清理收尾，辅助测试容器停止，代码和本地证据保留。未提交、未同步规范、未归档。恢复时先核对工作区新变更和验收来源，不重复使用过期报告。



## 恢复、合并回归与最终交付核对

2026-12-03 用户恢复工作，先合并 upstream/dev 到 dev（基础提交 958cfd2），再恢复保留的 stash。没有文本冲突，修正一处语义冲突：overview 的 eligible() 改为复用上游 readiness() 的轻量可投影计数，保持有效人工条目和扫描过滤规则一致；报告身份仍走 identity()。新增人工单条、全部不可投影、混合过滤三组单元测试，并核对 F01–F13、三份 delta 和接口合同。其余实现范围未扩展。

### 当前源码验证

最新完整受测指纹为 `7042c52be9c4cb2e7a881550ecaad0b7b608ad2c41eb849455032e3a570283cb`，取代上文暂停前指纹作为当前默认单测与覆盖率依据。证据根目录为仓库根下 `.migration-reports/stash-restore-20261203/`，包括 `verification.md`、`java-tests.log`、`python-tests.log`、`coverage-gate.json`、`surefire-reports/`、`jacoco/` 和 `python-html/`。不提交运行日志或凭据。

Java 2,678 项，0 失败、0 错误、17 项环境条件测试跳过；Python 274 项通过。默认 `clean verify` 与完整源码指纹/覆盖范围门禁均通过；真实数据库验证另在独立容器执行，不混入默认覆盖率。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| Java 整体 | 96.4930% | 91.6624% |
| project | 98.6817% | 94.6768% |
| source.baseline | 98.2891% | 90.9769% |
| ai.migration | 95.2727% | 90.5039% |
| report.review | 94.4366% | 91.3775% |
| agentruntime（同工作区 Codex 改动） | 99.3056% | 92.6471% |
| codexprovider（同工作区 Codex 改动） | 96.8188% | 92.4797% |
| worker（同工作区 Codex 改动） | 96.8750% | 93.5146% |
| Python 自有生产代码整体 | 98.2238% | 96.3612% |

实际关键命令（工作目录为仓库根）：

```powershell
docker buildx build --builder rvport-local-builder --target unit-test --load -t rvport-stash-verify-unit:local --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -f backend/Dockerfile .
docker exec rvport-stash-verify-unit mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec rvport-stash-verify-unit python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-stash-verify-unit python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/receipt.json --python-json /tmp/python.json
docker exec rvport-stash-verify-cli docker compose --parallel 1 --env-file .migration-reports/stash-restore-20261203/compose.env -f docker-compose.yml -f .migration-reports/stash-restore-20261203/compose.override.yml build --builder rvport-local-builder
docker compose --parallel 1 --env-file .migration-reports/stash-restore-20261203/compose.env -f docker-compose.yml -f .migration-reports/stash-restore-20261203/compose.override.yml up -d --wait --no-build --pull never --wait-timeout 180
docker exec rvport-stash-verify-client python3 /tmp/smoke.py
docker exec rvport-stash-verify-client python3 /tmp/workflow-smoke.py
docker exec rvport-stash-verify-dbtest mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' '-Dtest=SourceWorkflowQueryDatabaseTests' test
```

专用项目 rvport-stash-verify 全量构建、7 个默认服务启动、健康及 Worker 消费通过；重跑源码导入、KB、标准报告、分页、人工条目、幂等、个人绑定迁移资格、EDITING/BASELINE_PENDING 的8节点状态、NONE确认、重新扫描生成报告、历史读取、SSE与权威重读。真实 PostgreSQL 迁移身份/版本/租约测试通过且夹具回滚。API/Worker 最终日志没有 ERROR/Exception。验收设施曾出现 MinIO 密钥不一致导致 403，已只修正隔离配置后重跑；完整过程与失败记录见私有证据目录。

暂停前的受控 AI 发布、自动链、回滚、权限、大报告性能和故障实验属于前一轮已完成证据；本轮重新执行完整默认单测和受合并影响的集成路径，不把前轮所有实验冒充为本轮重跑。前端源码未变，沿用紧邻合并验证的同源码 lint/typecheck、235 文件/1,632 项普通测试结果（`.migration-reports/upstream-dev-20261203/`）；本轮 Compose 重新构建前端生产镜像。前端、工具源码和远程环境未修改。

### 环境边界和完成状态

两轮独立验收资源均已清理或停止保留，当前合并验收的专用容器、网络和数据卷已全部清理。随后用户另行明确要求更新本地测试容器，才将已验证且源码指纹一致的镜像 `38ee4adca12d44b9ccb4303bf1860c18b51f9333fb18cbd80dc4658db71e2221` 部署到本地 API/Worker；原数据、配置与前端不变，API UP、Worker ONLINE。此次授权部署单列于 `.migration-reports/local-update-20261203/`，不冒充独立验收，也不再声称用户测试镜像从未更新。

最终核对：历史任务及报告未重写，无新执行前置，无前端/工具代码修改；所有实际受影响包达标，证据和契约已整理；6.9 与 7.1 完成。用户本次授权仅同步和归档本 change，不归档 Codex change，不提交或推送；stash 保留。归档前后执行 OpenSpec 严格校验，保留未涉及的主规范内容。
