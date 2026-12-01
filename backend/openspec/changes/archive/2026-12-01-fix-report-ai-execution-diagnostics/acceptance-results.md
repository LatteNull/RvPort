# 实施与验收记录

验收日期：2026-12-01。38 项任务完成；默认独立单测、覆盖率、真实 DSH 大输入成功/恢复及最终独立 Compose 验收均通过。本记录不等同于已经 sync、archive 或提交代码。

## 范围与证据边界

- 分支 `dev`，起点 `54d75c426c4003b003976339b23f3c2fdab33fe2`，OpenSpec 根 `backend/openspec`。
- 仅修改后端。保留根 README 及用户已有文档/图片改动；没有修改前端、工具源码、远程环境，也没有提交、推送或归档。
- 外部信息只有 DSH、AVX example、约 800 多条、进度 35% 和通用错误；没有实际镜像/CLI 身份、模型、失败批次、退出码或上游证据。**本地受控复现不等于已经确定外部故障根因。**
- 已确认诊断缺陷：报告原运行时丢弃实际退出/批次事实；共享输出限额可能丢失 stderr 末尾错误。现已分流有界采集、保存真实 attempt/批次身份，采用白名单双语诊断和分类有界重试。
- 本地实际确认并修复两处集成问题：DSH rc.8 依赖缓存链接被错误拒绝；取消中的 JDBC 收尾受中断影响，导致任务已取消但报告暂留运行态。未升级或修改第三方 DSH。

## 独立资源、镜像与输入

Compose 项目 `rvport-report-ai-diagnostics` 使用专用网络 `rvport-report-ai-diagnostics-infra`、专用卷和假测试账号。服务仅在 Docker 隔离网络访问，不映射宿主端口；不连接真实部署库、远程模型或 SSH。模型协议服务是验收辅助容器，不增加产品 Compose 基础设施。

| 资源 | 上限 |
|---|---|
| 单元测试容器 | 6 GiB、2 CPU，Maven 1536 MiB/2 processors |
| API | 2 GiB、2 CPU，JVM 1 GiB |
| Worker | 4 GiB、2 CPU，JVM 1536 MiB，任务并发 1 |
| PostgreSQL | 1 GiB、1 CPU |
| 其他默认服务/模型夹具 | 256–512 MiB、1 CPU |

最终单测镜像 `rvport-report-ai-diagnostics-unit:final-v2`：`a07e76cc11a61f4859edb82a223a3205451b937750558df16501050f58e5b639`。

最终 API/Worker 镜像 `rvport-report-ai-diagnostics-backend:local`：`be53d50b8a5fbb4765720625a92a35c82b06c0208604c98baebdb66de506aa34`。全部默认服务完整构建通过；一次 `up -d --wait` 退出 0。Worker 没有产品 healthcheck，另以注册心跳、任务消费和真实业务验证。

初次构建因 LLVM 发布包下载缓慢中止。独立验收 Dockerfile 使用已校验的 LLVM 21.1.8 缓存（bundle SHA-256 `b456e58a78fc48d9f0cf3d767762840baf0346806f71d399d1dfffff58c5b489`）重新编译当前后端及工具；没有修改产品 Dockerfile 或用旧业务镜像替代验证。

真实 DSH 为锁定的 `0.1.0-rc.8`，入口、安装清单版本及 lock integrity 一致。初始离线 DSH 容器另以 `--network none` 执行沙箱自检（退出 0）和回环模型实验。固定版本真实 401 响应产生 `dsh: AUTH: 401 ...`、退出 1；公开诊断不保留后面的正文。

后端验收源码由 100 个不同文件/函数的 AVX load/add/store 片段构成，适用仓库自身许可，明确属于同类扩展输入，并非用户外部原始 example。未修改的实际扫描器产生 **800 个唯一位置/ID、25 批**，不是复制条目 ID。扫描 JSON 为 4938692 bytes，SHA-256 `c695d382b2b515ca3b55f36b74791ec337c0a0f1a23f59a67ff2d7adeb5eb93d`。经正式上传和 KB_SCAN 持久化后生成报告。固定源码与扫描输出保存在本地验收报告目录。

DSH 实际执行工具，分页读取固定证据和源码并写出结果；后端逐项验证后发布。模型响应是确定性协议夹具，**不代表真实模型判断质量**。

## 默认独立单测与覆盖率

最终镜像未启用数据库测试开关，也未加入业务网络，执行默认等价 `clean verify`：**2641 项，14 项条件跳过，2627 项执行，失败/错误 0**。JaCoCo 实际采集 1039 个编译类，Maven check 通过。Python 全量 **227 项通过**；新增及复用模型夹具独立 **10 项通过**（新增 4、复用 6）。

| 范围 | 行 covered/total | 分支 covered/total |
|---|---:|---:|
| Java 整体 | 28942/29994，96.49% | 13987/15280，91.54% |
| codexprovider 完整包 | 666/689，96.66% | 397/432，91.90% |
| report.review 完整包 | 1860/1978，94.03% | 1646/1813，90.79% |
| worker 完整包 | 1209/1248，96.88% | 447/478，93.51% |
| agentruntime 共享调用回归 | 285/287，99.30% | 63/68，92.65% |
| 全部自有运行 Python | 1556/1585，98.17% | 653/679，96.17% |
| agent_process_supervisor.py | 84/85，98.82% | 27/28，96.43% |
| report_review_sandbox.py | 120/123，97.56% | 43/46，93.48% |
| 新增 report_ai_diagnostics_model.py | 89/90，98.89% | 32/34，94.12% |
| 复用 source_baseline_model.py | 43/44，97.73% | 14/15，93.33% |

统计包含未加载源码，所有 Java 包与自有 Python 文件均通过门禁；Java 仅排除 jOOQ 自动生成代码，Python 排除第三方 node_modules。运行 Python 加两份模型夹具合计 1688/1719 行（98.20%）、699/728 分支（96.02%）。未缩小分母、降低门槛或使用条件数据库测试补默认覆盖率。

源码及测试指纹：`dbacdace22e1dd050c8205562ebee64cfab59ab5633eb0c36780f99192b61a76`。实际 exec/XML、采集 session、报告时间和编译类完整性通过核验；宿主当前源码与测试容器指纹一致。复制实际报告到独立临时目录，缺失/空/过期 exec、缺失/空/过期 XML、低行覆盖率、低分支覆盖率、源码不匹配 **9 种负例全部被拒绝**，正式报告未被修改。

补跑独立数据库条件测试 `ReportReviewDatabaseTests,TaskDeliveryRecoveryDatabaseTests,TaskAttemptDatabaseIT` **12 项通过**。最终取消修复定向回归连同这些事务测试共 **78 项通过**。覆盖诊断/真实 attempt 往返、失败后成功摘要清理、检查点幂等与身份隔离、跨 attempt 预算和结算幂等、行锁竞争、迟到写入及取消报告终态。初次夹具短摘要违反数据库 CHECK，已修正为合法 64 位摘要并重跑；不掩盖该次夹具失败。

## 真实业务结果

| 用例 | 任务 / 报告 | 实际结果 |
|---|---|---|
| 实际 KB 扫描 | `65c0c7f2-7f44-4f23-9e7f-226a3f34f695` | 800 项实际扫描结果 |
| 普通报告 800 项 | `d47b8ca0-bdb9-4d5c-b3e9-bfccb8dcb397` / `a8999036-c07c-47fa-8b80-ef37e8ce0826` | SUCCEEDED，800 项 |
| 无故障 AI 800 项 | `e2a89661-8f8f-420b-bc86-ee10903f2b42` / `cc5837a7-472a-4ea8-a0fa-68a1b41980ff` | SUCCEEDED，25 批；expected=valid=800；800 TO_FIX、0 待复核、UNCONFIRMED |
| 首轮中途失败恢复 | `40102241-b2cb-4df8-b8bc-99377b57256c` / `d235e365-61a1-4803-9a4c-2242008b0cdd` | 第 4 批退出 1、SERVICE_UNAVAILABLE；最终 25 批/800 项；复用前三批，累计计费 328 秒，82 次协议请求中 7 次故障 |
| 最终镜像中途失败恢复 | `d50bdc2b-a7d9-4960-9caf-c7e50ad56856` / `92dc846a-d8ff-43b0-a3b2-71fe5b6746eb` | SUCCEEDED，25 检查点、800 唯一有效结果；前三批复用，2 个真实 attempt；累计计费 308 秒，82 次协议请求含 7 次故障 |
| 最终镜像持续失败 800 项 | `39b79f14-4d3d-4270-9082-d9a404f67fbf` / `5156e7af-08c1-461d-a716-39492dd18216` | 前三批成功，第 4 批连续三轮失败后明确 FAILED；800 项不残缺发布 |
| 最终首次执行取消 | `4a204367-4e71-4992-8dbe-9cb3a7bc83ae` / `dfb2eff0-4123-4e85-b339-cc23c1ff0e30` | 模型收到请求后取消；任务/报告及时 CANCELLED，旧句柄 CANCELLED |
| 最终重试期间取消 | `bf877c4f-b69a-487d-a4a0-103ae6db4859` / `e674f763-9511-4d66-bd18-7d4a8bdcbe57` | 第三轮执行取消；任务/报告 CANCELLED，未出现 JDBC 中断收尾错误 |
| 最终认证失败 | `db0e7e8c-36e8-4f06-91d9-2377faf54c26` / `29a5b5fd-fb41-4eba-a3b2-f632c4b0268b` | FAILED，AUTHENTICATION、NON_RETRYABLE，仅 1 个后端 attempt，未发布制品 |
| 最终持续 503 | `96900068-72ed-4e43-b5f5-f62a3787a6bf` / `5fffdc58-0a8a-41d1-9e24-8455a1d2870d` | FAILED，3 个 attempt、21 次模型协议请求，ATTEMPTS_EXHAUSTED，未发布制品 |
| 最终标准报告 | `cce58f9b-2685-4135-a7c5-c81584c0085f` / `5e6f02c1-355d-4dae-8d07-814bcece6183` | SUCCEEDED，8 项，模型请求 0 |

前两次完整 800 项成功/恢复发生在取消收尾补充修复前；最终镜像再次完成同规模恢复，没有以旧镜像记录替代最终验证。持续失败的 800 项用例未及时解除故障，按三次上限正确终结，另建新任务自动监测持久失败后解除；该次持续失败不计为恢复成功。

最终恢复任务：失败 attempt `bee92220-ef86-423a-b0c4-d7e4b8d9c188`，第 4 批真实退出 1、SERVICE_UNAVAILABLE；已验证 3 批/96 项，剩余预算 7150 秒。实际记录失败后才解除故障，日志恰有 3 次 REUSED 和 1 次 EXECUTION_FAILURE；成功后 task.errorCode/diagnostics 为 null，报告 summary/review 无旧失败诊断，历史追加日志仍可读。最终 800 TO_FIX、0 待复核、UNCONFIRMED，重复投递后仍只有原来 2 个执行句柄。

DSH 本身对一次 503 窗口内部请求 7 次，随后真实退出 1；后端只在此后记录独立 attempt 失败并执行有界恢复。最终认证失败只有 1 个后端 attempt，但 CLI 内部实际发出 2 次请求；初始验收脚本错误断言 HTTP 请求必须为 1，修正为核对后端 attempt、失败日志及 NON_RETRYABLE，不改变业务代码或放宽后端重试要求。持续 503 正确以 3 个 attempt 终结。

重复投递已有成功、失败、取消任务，句柄数量分别仍为 1/1/1，没有重新调用 Agent；最终恢复成功任务重复投递后句柄仍为 2。取消后旧报告仍可读，不保留部分发布制品；全部验收任务结束后活动报告运行数为 0，Worker 没有残留 DSH 进程。预算耗尽、未知错误、清理不全、配置变更不复用、迟到写入等分支另由默认单测和事务测试覆盖，不将这些单测冒称真实 DSH 故障。

## 安全、兼容与验收矩阵

上游故意返回假 `PRIVATE_FAKE_SENTINEL`、Bearer 与 URL userinfo/query。实际核对报告 JSON、数据库安全诊断、任务日志文件、下载、增量、SSE 及 Worker 日志，均未出现这些正文。普通非项目用户访问报告、任务、日志及 SSE 九类入口返回 404；下载同样拒绝。最终镜像认证失败再次逐项验证相同出口，summary/review 的诊断一致。开始新 attempt 后运行摘要与上一轮失败摘要允许不同；恢复成功后当前 summary/review 无旧失败，追加日志保留历史。

| 编号 | 实际覆盖 |
|---|---|
| V01–V03 | 默认单测真实子进程与共享采集：双流头尾、长行/碎片/Unicode、stdin、退出事实、超时、孤儿进程、控制文件错误 |
| V04–V05 | 固定 DSH 401/503 终态；跨块秘密、URL/ANSI/源码、截断与多终态伪造单测；实际读取/日志/下载/SSE 安全检查 |
| V06–V10 | 默认单测与 12 项事务测试；真实 attempt、预算与计划隔离、取消终态、权限隔离和历史读取 |
| V11 | 800 项/25 批真实 DSH 完整成功，正式发布制品和正确草稿状态 |
| V12 | 两轮完整恢复通过；最终镜像第 4 批非零退出后恢复，25 批/800 项，3 批复用且预算未归零 |
| V13 | 默认单测、最终真实认证/三次耗尽/取消/重复投递通过；无残缺发布、活动运行或 DSH 进程遗留 |
| V14 | 真实 Python 子进程 200000 stdout bytes 后 stderr 末尾错误仍保留；伪造控制标记无效。未复现 DSH 自发大量噪声，不冒称该项是 DSH 实测 |
| V15–V16 | 上述完整统计、实际门禁和 9 种负例 |
| V17 | 最终所有默认服务构建及启动通过；标准、完整增强、恢复、失败历史和日志全部通过 |

## 实际命令与报告

以下从仓库根执行。运行配置和原始结果留在忽略目录，不公开真实凭据。全部执行均在 Docker 中；OpenSpec 内容校验在后端根执行。

```powershell
docker build --target unit-test -t rvport-report-ai-diagnostics-unit:final-v2 -f backend/Dockerfile --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' .
docker run -d --name rvport-report-ai-diagnostics-unit-final-v2 --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' --entrypoint sleep rvport-report-ai-diagnostics-unit:final-v2 infinity
docker exec rvport-report-ai-diagnostics-unit-final-v2 python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-start.json
docker exec rvport-report-ai-diagnostics-unit-final-v2 mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-report-ai-diagnostics-unit-final-v2 python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-report-ai-diagnostics-unit-final-v2 python3 -m coverage json -o /tmp/coverage-python.json
docker exec rvport-report-ai-diagnostics-unit-final-v2 python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-start.json --python-json /tmp/coverage-python.json
docker exec -e PYTHONPATH=/workspace/backend/src/test/fixtures rvport-report-ai-diagnostics-unit-final-v2 python3 -m coverage run --data-file=/tmp/fixture.coverage --branch --source=report_ai_diagnostics_model,source_baseline_model -m pytest -q src/test/python/test_report_ai_diagnostics_model.py src/test/python/test_source_baseline_model.py
docker exec rvport-report-ai-diagnostics-unit-final-v2 python3 -m coverage json --data-file=/tmp/fixture.coverage -o /tmp/fixture-coverage.json
docker compose --parallel 1 --env-file .migration-reports/report-ai-diagnostics/compose.env -f docker-compose.yml -f .migration-reports/report-ai-diagnostics/compose.override.yml -p rvport-report-ai-diagnostics build
docker compose --env-file .migration-reports/report-ai-diagnostics/compose.env -f docker-compose.yml -f .migration-reports/report-ai-diagnostics/compose.override.yml -p rvport-report-ai-diagnostics up -d --wait
```

事务/取消定向命令（凭据均为隔离测试账号；数据库 diagnostics_attempt 及角色 fixture 已在专用 PostgreSQL 内创建）：

```powershell
docker exec -e RVPORT_REPORT_REVIEW_DB_TEST=true -e RVPORT_MIGRATION_TEST_JDBC_URL=jdbc:postgresql://postgres:5432/rvport -e RVPORT_MIGRATION_TEST_USERNAME=rvport -e RVPORT_MIGRATION_TEST_PASSWORD=local-diagnostics-db -e RVPORT_FINALIZATION_DB_TEST=true -e RVPORT_FINALIZATION_JDBC_URL=jdbc:postgresql://postgres:5432/diagnostics_attempt rvport-report-ai-diagnostics-dev mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' '-Dtest=ReportAiReviewRuntimeTests,ReportReviewRuntimeServiceTests,TaskWorkerServiceTests,ReportReviewDatabaseTests,TaskDeliveryRecoveryDatabaseTests,TaskAttemptDatabaseIT' test
```

上述测试、门禁、构建及启动最终退出码均为 0。后端根 `openspec validate fix-report-ai-execution-diagnostics --strict` 通过。

报告目录：仓库根 `.migration-reports/report-ai-diagnostics/final/`，包含 Surefire、JaCoCo HTML/XML/exec、Python/夹具覆盖率、门禁 receipt 和负例 JSON、数据库及取消定向测试日志、业务/安全证据。构建和启动日志位于其上级目录。接口说明见 `docs/report-ai-execution-diagnostics.zh-CN.md`；纯假身份联调片段见 `src/test/fixtures/report_ai_execution_diagnostics.json`。

## 外部故障后续取证

本轮已经补齐定位所需信息，仍不能宣称修复了未经复现的外部原始故障。需要外部部署更新后提供：后端镜像/CLI 身份、安全 diagnosticId、真实 attempt、失败批次、退出码、分类、输出截断与清理状态、剩余预算及重试决定。不要提供 API Key 或原始含凭据日志。
