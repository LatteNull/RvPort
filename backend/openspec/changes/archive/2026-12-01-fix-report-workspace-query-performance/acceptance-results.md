# 报告工作区查询优化验收记录

日期：2026-12-01。实现与验收完成。分支dev，仅修改backend；保留前一诊断change和用户其他未提交文件。未修改前端、工具源码或远程环境；未sync、archive、commit或push。

## 环境与证据

仓库根 `.migration-reports/report-workspace-query-performance/` 保存原始证据，日志、会话、数据和本地假凭据不提交。使用专用Compose项目 `rvport-report-query`、网络 `rvport-report-query-infra` 及项目命名卷。API 2 CPU/2 GiB、JVM 1 GiB；PostgreSQL 1 CPU/1 GiB；Worker 2 CPU/4 GiB、并发1；单测2 CPU/6 GiB、Maven 1536 MiB。所有编译、单测、覆盖率、数据库及HTTP实验在Docker内执行。

- 最终应用镜像 `rvport-report-query-backend:local`：`sha256:1cfc1f9b2fde33a487e357b600800f70960aa19b3952ce00aeed28f0148c2a50`。
- 最终单测镜像 `rvport-report-query-unit:final`：`sha256:75f8f08fcaef4cf6633967a8752b2e4161273e50efbe7e6b30130ec20f0bdf1a`。
- 覆盖率源码/测试指纹：`27f73c684d98ddb096424ce44098e914caba83a614b4a8bc7a62b03f6b7705f0`。
- Compose顺序完整构建三个有build的默认服务。验收Dockerfile复用工具链/依赖缓存，重新COPY并编译当前后端/工具源码、组装应用；未以旧JAR或旧测试报告替代当前验证。旧应用仅用于优化前对照。
- 构建启动日志：`compose-build-final.log`、`compose-up-final.log`。默认单测和门禁：`final/java.log`、`final/python.log`、`final/coverage.json`、`final/surefire-current/`、`final/jacoco-current/`、`final/jacoco-current.exec`。

## 性能

两个夹具各800唯一条目、100固定文件，含人工/扫描来源、三种复核状态、零发现/不可读文件、未定位项。使用纯假身份及可重复公开正文填充，没有复制ID或删减应返回证据；不冒充前端同事的真实数据。

| 夹具 | manifest文本bytes | TOAST存储bytes | SHA-256 |
|---|---:|---:|---|
| 38 MB | 38,822,428 | 647,645 | `42a8d38e772fe7e72ee334500ac01c9a11ca54f006dc7092020801797f3d720c` |
| 53 MB | 53,822,428 | 822,024 | `a9fb84a35c7d1ea3c895301664ecda126120e987d636fff68c61273a0a11f5d1` |

同数据、同资源，计时包含完整HTTP读取。最终实现每组预热1次、测10次。旧实现38 MB文件树10次，其他各3次预热后样本，全部保留；p95使用nearest-rank。性能测量不与构建/测试并行。

| 数据/接口 | 旧中位数 | 新中位数 | 新p95 | 改善 | 响应bytes |
|---|---:|---:|---:|---:|---:|
| 38 MB source-files，pageSize=50 | 51.356秒 | 38.62毫秒 | 68.45毫秒 | 99.92% | 432 |
| 38 MB review-items，pageSize=10 | 45.965秒 | 50.35毫秒 | 60.22毫秒 | 99.89% | 489,477 |
| 53 MB source-files，pageSize=50 | 70.207秒 | 19.31毫秒 | 25.29毫秒 | 99.97% | 432 |
| 53 MB review-items，pageSize=10 | 66.033秒 | 39.75毫秒 | 99.96毫秒 | 99.94% | 676,834 |

树响应是根层1个目录，不是整棵目录树；列表total=800，本页10条。新旧响应字节数、条目数和计数一致。文件树保留轻量全文件索引构树及已知路径搜索；列表由数据库分页后只加载本页正文。

- 关键词、字面 `%_\`、隐藏字段、状态/风险过滤、路径倒序、深页/空页，每项预热1次测10次：最大p95 **93.50毫秒**（门槛3秒）。
- 每组双接口同时读取5轮：最大 **62.52毫秒**（门槛5秒）。
- 每个主请求前重启API并等待健康：首次 **243.28、246.88、155.03、281.62毫秒**（门槛5秒）。没有清理系统/PostgreSQL缓存。
- EXPLAIN ANALYZE/BUFFERS：旧逐项manifest提取 **54,101.336 / 73,817.213毫秒**；新页查询 **0.141 / 0.123毫秒**、固定文件索引 **0.136 / 0.108毫秒**、文件状态聚合 **0.703 / 0.644毫秒**。SQL时间不含HTTP传输，不替代上表。
- 派生投影行存储合计1,274,536 / 1,618,572 bytes；展示证据文本38,063,090 / 53,063,090 bytes；搜索片段文本38,117,662 / 53,117,662 bytes。保留必要展示和检索副本，以空间换取读取速度，没有复制整份manifest。
- 内存采样：API约476 MiB/2 GiB，Worker约502 MiB/4 GiB，PostgreSQL约210 MiB/1 GiB。此为采样而非精确峰值。
- 原始证据：`baseline-http.json`、`final-http.json`、`cold-http.json`、`sql-plans.txt`、`fixture-metadata-before.csv`、`fixture-metadata-after.csv`、`projection-size.csv`、`memory-after.txt`。

## 正确性、升级与流程

| 验收 | 实际证据 |
|---|---|
| Q01/Q02 | `ReviewQueryTests`、`ReportQueryDatabaseTests`对照旧算法：6种排序×升降序×11种关键词、各页合并及组合过滤，null、未知风险、UUID平局、中文/补充字符、时间表示、字段边界、隐藏字段。真实SQL对照通过。 |
| Q03/Q04 | 树/列表独立单测覆盖根/子目录/关键词、零发现/不可读、未知路径、分页及全局/过滤统计；结构断言禁止全manifest/items及逐行大JSON提取，空页保留total。 |
| Q05 | 发布事务及人工新增/处置同步投影；真实DB验证即时检索、回滚、旧应用正文更新使投影失效；HTTP验证单次/批量INCLUDE、EXCLUDE、RESTORE、幂等及旧版本409。 |
| Q06 | 旧应用创建两份大报告后升级，manifest摘要及条目/文件数不变；独立空库完成0143三项迁移、admin初始化、health UP。故障回滚/并发重启恢复通过，详见下文。无复核记录历史报告review:null，工作区保持409 REPORT_REVIEW_UNAVAILABLE。 |
| Q07 | 真实PostgreSQL两连接验证REPEATABLE READ中的页/计数/版本一致；另一事务提交后新事务可见新版本，不使用长排他读取锁。 |
| Q08 | 两个普通用户各自创建项目、上传、KB扫描和报告，交叉访问树/列表/详情/context/search共10项均404 PROJECT_NOT_FOUND；admin可读，但跨报告item/file键4项仍404。历史源码、确认下载及人工继承通过。 |
| Q09/Q10 | 默认Java/Python/夹具单测、整体及完整模块90%门禁通过；六项缺失/陈旧/低覆盖率负例拒绝，正式结果仍通过。 |
| Q11/Q12 | 同数据SQL计划、结构断言和全部HTTP/冷启动/并发样本达到既定门槛。 |
| Q13 | 根目录顺序完整build、单次up -d --wait通过；API/基础设施/frontend健康，Worker启动并实际完成任务。普通报告→固定源码→跨500/501行人工项→单批处置→确认及JSON/HTML下载→重新生成继承→历史只读通过。 |

写入点审计：`MigrationStatusWriter.apply/applyFailure/writeStatuses/writeFailed/resetToBaseline`只修改六个内部迁移追溯字段，不参与正文白名单/筛选/排序。触发器对此豁免，详情仍实时读取original_snapshot。真实DB覆盖迁移写入、失败及回滚，原结论不变；继承/迁移输入继续轻量查询。发布attempt围栏、失败报告不建可用草稿、事务回滚由原有及新增单测覆盖。

升级实测发现并修复：自定义Liquibase Bean未被Boot初始化注解可靠排序，改为显式等待其初始化；PL/pgSQL IF中的CASE加括号以避免解析错误。最终镜像包含修复，并通过默认单测和真实迁移。

故障演练：专用库将53 MB夹具投影版本改为0、删除一个固定文件索引，加NOT VALID约束阻止补齐。API启动记录安全的report/reason/failureType，未带正文；回滚后仍为版本0、ready=false、99文件。移除约束，同时启动API/Worker，项目锁使二者只补齐一次，恢复版本1、ready=true、100文件。报告业务事实未改。演练脚本初次误要求Worker必须有Docker Health配置，已修正为进程启动日志及实际任务行为判定，完整复验退出0。

附加数据库测试5项（ReportQueryDatabaseTests、ReportReviewDatabaseTests）和MigrationStatusWriterDbTests 1项通过；不用于填补默认独立单测覆盖率。证据：`database-tests.log`、`migration-database-tests.log`、`business-results.json`、`permissions-results.json`、`legacy-read.txt`、`empty-db-check.txt`、`recovery-*.txt`。

## 单元测试与覆盖率

默认Java `clean verify`退出0：2,652项登记，16项额外数据库条件测试未启用，独立执行2,636项，0失败/错误。全量Python230项通过；两个完整夹具模块另7项通过。

| 范围 | 行 | 分支 |
|---|---:|---:|
| 后端全部Java自有代码 | 29,073/30,124 = **96.5111%** | 14,073/15,363 = **91.6032%** |
| 完整report.review包 | 1,990/2,108 = **94.4023%** | 1,730/1,896 = **91.2447%** |
| 共享report包 | 672/693 = **96.9697%** | 230/252 = **91.2698%** |
| 全部生产Python | 1,556/1,585 = **98.1703%** | 653/679 = **96.1708%** |
| 新增report_query_fixture模块 | 46/46 = **100%** | 14/14 = **100%** |
| 复用诊断夹具模块 | 89/90 = **98.8889%** | 32/34 = **94.1176%** |

门禁检查全部Java包/Python文件，包含未加载源码；未降低范围或阈值。Java仅排除jOOQ自动生成代码，Python排除第三方node_modules。SQL行/分支覆盖率不可用，使用真实迁移、触发器、事务及故障演练验证。

JaCoCo exec 774,706 bytes、XML 4,116,836 bytes，匹配本轮session/编译类/源码指纹。独立复制正式证据后验证缺exec、空XML、旧报告、源码不匹配、低覆盖率、旧session全部拒绝，再校验正式结果仍通过，见`final/negative-gates.json`。

## 实际命令

从仓库根执行。以下最终命令均退出0；重定向日志保存在证据目录。创建镜像/容器名称是本轮实际名称，重复执行需使用新的独立名称。

```powershell
docker build --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-report-query-unit:final -f backend/Dockerfile .
docker run -d --name rvport-report-query-unit-final --network rvport-report-query-infra --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' --entrypoint sh rvport-report-query-unit:final -c 'sleep infinity'
docker exec rvport-report-query-unit-final python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/report-query-start.json
docker exec rvport-report-query-unit-final mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-report-query-unit-final python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-report-query-unit-final python3 -m coverage json -o /tmp/report-query-python.json
docker exec rvport-report-query-unit-final python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/report-query-start.json --python-json /tmp/report-query-python.json
docker exec -e PYTHONPATH=/workspace/backend/src/test/fixtures -e COVERAGE_FILE=/tmp/report-query-fixtures.coverage rvport-report-query-unit-final python3 -m coverage run --branch --source=report_query_fixture,report_ai_diagnostics_model -m pytest -q src/test/python/test_report_query_fixture.py src/test/python/test_report_ai_diagnostics_model.py
docker exec rvport-report-query-unit-final python3 /tmp/negative-gates.py
docker exec --env-file .migration-reports/report-workspace-query-performance/database-test.env rvport-report-query-dev mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository -Dtest=ReportQueryDatabaseTests,ReportReviewDatabaseTests test
docker exec --env-file .migration-reports/report-workspace-query-performance/database-test.env -e RVPORT_AI_MIGRATION_DB_TEST=true rvport-report-query-dev mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository -Dtest=MigrationStatusWriterDbTests test
docker compose --parallel 1 --env-file .migration-reports/report-workspace-query-performance/compose.env -f docker-compose.yml -f .migration-reports/report-workspace-query-performance/compose.override.yml -p rvport-report-query build
docker compose --env-file .migration-reports/report-workspace-query-performance/compose.env -f docker-compose.yml -f .migration-reports/report-workspace-query-performance/compose.override.yml -p rvport-report-query up -d --wait
docker exec rvport-report-query-dev python3 /tmp/measure-final.py
docker exec rvport-report-query-dev python3 /tmp/business-flow.py
docker exec rvport-report-query-dev python3 /tmp/permissions.py
```

OpenSpec在backend根执行 `openspec validate fix-report-workspace-query-performance --strict`。本地证据不代表前端同事环境已升级；其现场耗时仍需部署后复验。
