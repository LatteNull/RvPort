# 后端实施与验收记录

日期：2026-12-04。分支 `dev`，基线提交 `062b7e663657880987b6ec36f1e3eee1dc90b718`。本轮仅修改 backend；工作区原有工具变更及其他 change 均保留。未修改前端、工具源码、远程环境或当前用户测试部署，未 commit/push。

## 实现与测试映射

| 实现 | 验证 |
|---|---|
| KbCandidatePolicy、KbFindingCounts | KbCandidatePolicyTests：三类资格、26/21/4/1、NULL/非法类型/矛盾、完整低风险候选、纯提示、保留原始摘要；KbCandidateDatabaseTests：Java/SQL 一致 |
| FindingListRequest、KbScanRepository | KbScanRepositoryTests：同一条件 count/list、显式 ALL、聚合 SQL；数据库各 view 跨页无重复/漏项、筛选总数及空运行 |
| KbScanService、KbScanResponse | 服务权限、非法 view、默认值和响应独立计数单元；Compose 四种视图越权 404、排除项详情仍可追溯 |
| ReportInputSelectionPolicy、ReviewSnapshotFactory | 原始事实与候选分离、零候选来源仍有效、旧人工 TO_FIX 不复活排除项、既有人工项继承回归 |
| ReportReviewManifest、ReportReviewRenderer、ReportAiBatchPlan | 固定策略版本、旧 manifest 缺失版本回退、批次摘要保留策略及迁移投影版本、稳定排序、重试及预算既有回归 |
| 既有报告生成、AI、确认清单 | 默认完整单元及 Compose：幂等重放、旧 token、固定来源、AI 默认状态、人工决定继承、历史只读/下载、零候选空清单 |
| pom 覆盖率门禁 | JaCoCo 整体/全部包 90% 门槛不变；新增执行数据及 XML 缺失必失败的 verify 门禁，负向实测后恢复通过 |

受影响业务包为 `cn.rvport.backend.kb`、`cn.rvport.backend.report.review`。全量回归还修正了一处既有 SkillRepositoryTests 的时序假设：真实 `git status` 在零等待前可能已完成，改用未完成的 fake git 进程验证超时，不修改业务实现或删除超时断言。

## 默认独立单元与覆盖率

在 Docker 中执行默认 `mvn -B clean verify`（实际附带本地 Maven 缓存参数），容器限制 2 CPU / 6 GiB。最终 **2692 项，0 失败，0 错误，18 项按既有外部环境条件跳过**；其中本 change 的数据库集成测试单独启用并通过，不把它的覆盖率合并进默认单元结果。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| 后端整体 | 96.4974% | 91.6774% |
| kb | 97.2588% | 91.8455% |
| report.review | 94.4471% | 91.4046% |
| ai.migration.executor（稳定化既有测试） | 95.5497% | 95.2174% |

JaCoCo 纳入未加载的自有可执行类；仅沿用 `cn/rvport/backend/jooq/**` 自动生成代码排除。没有降低门槛、缩小自有源码范围或使用集成覆盖率补足单元。

缺失 `target/jacoco.exec`、缺失 `target/site/jacoco/jacoco.xml` 两种负例分别返回退出码 1；恢复文件后同一门禁返回 0。核对错误为 `Coverage execution data or XML report is missing`。

实际命令（工作目录为仓库根；验收路径包含私有临时配置，不入库）：

```powershell
docker buildx build --builder rvport-local-builder --load --target unit-test -t rvport-kb-candidate-unit:local -f backend/Dockerfile backend/.migration-reports/kb-candidate-1204/context
docker create --name rvport-kb-candidate-unit-verified --memory=6g --cpus=2 rvport-kb-candidate-unit:local
docker cp backend/src/. rvport-kb-candidate-unit-verified:/workspace/backend/src/
docker cp backend/pom.xml rvport-kb-candidate-unit-verified:/workspace/backend/pom.xml
docker start -a rvport-kb-candidate-unit-verified
# 导出已验证容器为本轮临时 gate 镜像，补入最终源码后 clean verify；没有使用旧覆盖率报告。
docker exec rvport-kb-candidate-gate mvn -o -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec rvport-kb-candidate-gate mvn -o -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' antrun:run@require-coverage-artifacts
```

最终执行日志 `unit-complete.log`；报告 [JaCoCo](../../../../.migration-reports/kb-candidate-1204/jacoco/index.html)、[单元 XML](../../../../.migration-reports/kb-candidate-1204/surefire-reports)、[覆盖率明细](../../../../.migration-reports/kb-candidate-1204/coverage.json)。`source-hashes.json` 记录实际后端变更文件摘要。

## 真实 PostgreSQL 性能与语义

独立 PostgreSQL 18.4，2 CPU / 6 GiB；测试容器同样限 2 CPU / 6 GiB。仅使用本次专用网络和临时表。

- 832 条 finding，独立快照 50 MiB；每条额外携带 64 KiB 非重复原始证据，行证据总量 52 MiB。
- 覆盖三类正常结构、缺失字段、JSON 字符串代替布尔、矛盾阻断、未知严重级别、活动/未知路径。
- Java 与 SQL 分类逐项一致；ALL/CANDIDATES/EXCLUDED/HINTS 的全部分页、total、重复与遗漏均验证。
- 预热后串行 10 次，每次执行 count/list/aggregate 三条查询；耗时毫秒 `[932,995,1066,1157,1298,1438,1485,1490,1644,1823]`，**p95=1823 ms < 2000 ms**。仅轻量行证据的对照场景 p95=48 ms。
- SQL 与 `EXPLAIN (ANALYZE, BUFFERS)` 保存在 [database-large.log](../../../../.migration-reports/kb-candidate-1204/database-large.log)。查询没有连接或重复提取共享大快照；不存在分页后过滤或读取整次结果再内存分页。

测试入口为 `KbCandidateDatabaseTests`，显式设置 `RVPORT_KB_CANDIDATE_DB_TEST=true` 及专用数据库连接后，在 Docker 运行 `mvn ... '-Dtest=KbCandidateDatabaseTests' test`。集成结果不能代替上节默认单元门禁。

## 完整 Compose 与真实工具/Agent 消费

独立 project 为 `rvport-kb-candidate-1204`，专用网络、卷和端口；全部默认服务完整构建后一次 `up -d --wait` 启动通过。最终业务变更后再次完整构建及启动同一独立项目，默认服务健康，API/Worker 代表流程无未处理异常。所有源码与账号为验收新建，不连接真实 SSH、真实模型或用户数据。

```powershell
docker compose --env-file backend/.migration-reports/kb-candidate-1204/compose.env -p rvport-kb-candidate-1204 -f docker-compose.yml -f backend/.migration-reports/kb-candidate-1204/compose.override.yml build --builder rvport-local-builder
docker compose --env-file backend/.migration-reports/kb-candidate-1204/compose.env -p rvport-kb-candidate-1204 -f docker-compose.yml -f backend/.migration-reports/kb-candidate-1204/compose.override.yml up -d --wait
docker exec rvport-kb-candidate-client python /backend-tests/acceptance.py standard
docker exec rvport-kb-candidate-client python /backend-tests/acceptance.py ai <独立Worker内模拟模型端口>
```

- 真实工具扫描：混合源码 raw=3、candidates=2、excluded=1；排除项不在默认列表或报告复核项出现，可经 ALL/EXCLUDED/详情追溯。26/21/4/1 合同另有固定单元夹具和 26 项循环扩展数据库验证。
- 全部排除源码：raw=1、candidates=0，普通报告正常生成，显式确认 `CONFIRMED_EMPTY`。
- 无 KB 人工确认步骤；批量 INCLUDE、确认清单、同幂等键重放、同源码人工决定继承及历史报告下载 JSON 内容不变均通过。
- 真实 Codex CLI 对接 Worker 回环可控模型：只复核 2 个候选，1 个 `CONFIRMED_ISSUE` 默认 TO_FIX，另 1 个证据不足默认 PENDING_REVIEW。排除项不调用 Agent；零候选 AI 报告 `execution=NOT_REQUIRED`、expected=valid=0。
- 跨项目访问四个 view 均返回 404，不泄露计数。
- 工具新 summary/HTML 仍属于独立工具 change，未在本轮实施；本轮消费其现有结构化结论并在 API 规范化计数。历史工具制品不回写，不宣称新工具投影已交付。

最终证据为 `compose-build-complete.log`、`compose-up-complete.log`、`compose-standard-complete.log`、`compose-ai-complete.log`、`compose-standard.json`、`compose-ai.json`、`compose-health.jsonl`、`compose-services.log`，位于 [验收目录](../../../../.migration-reports/kb-candidate-1204)。

## 异常处理与交付边界

默认构建器曾遇到 MinIO Go 模块校验不匹配，日志保留为 `compose-build.log`；切换此前验证过的 `rvport-local-builder` 后，固定来源及校验规则保持不变，完整构建通过。未绕过校验、修改工具或使用旧镜像代替候选构建。

单元曾遇到上述 git 超时测试竞争，修正测试并重跑完整门禁通过。临时容器在验证过程中被外部移除过，重新创建本轮命名资源继续；未重启 Docker 引擎或用户部署。最终只清理本轮命名容器、网络、数据卷和临时镜像；不执行全局 prune。清理证据见 `cleanup.log`。

## 2026-12-08 当前版本提交前复验

为覆盖验收后合入的仓库更新，本轮从暂存树 `f85079c58546214aab614eee5fd5e89e78682209` 导出独立测试输入，3453 个文件与 Git blob 逐项一致。以下命令从仓库根执行，源码、日志和报告保存在忽略的 `backend/.migration-reports/kb-commit-1208/`：

```powershell
$evidence = 'backend/.migration-reports/kb-commit-1208'
docker buildx build --builder rvport-local-builder --load --target unit-test -t rvport-kb-backend-commit:1208 -f "$evidence/unit-context/backend/Dockerfile" "$evidence/unit-context"
docker network create rvport-kb-backend-commit-1208
docker run --name rvport-kb-backend-commit-1208 --network rvport-kb-backend-commit-1208 --memory=6g --cpus=2 --env MAVEN_OPTS=-Xmx1536m rvport-kb-backend-commit:1208
docker cp rvport-kb-backend-commit-1208:/workspace/backend/target/site/jacoco "$evidence/jacoco"
docker cp rvport-kb-backend-commit-1208:/workspace/backend/target/surefire-reports "$evidence/surefire-reports"
docker cp rvport-kb-backend-commit-1208:/workspace/backend/target/jacoco.exec "$evidence/jacoco.exec"
docker rm rvport-kb-backend-commit-1208
docker network rm rvport-kb-backend-commit-1208
docker image rm rvport-kb-backend-commit:1208
```

默认入口执行 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify`，**2803 项，0 失败、0 错误、18 项按既有外部环境条件跳过**，构建退出 0。JaCoCo 实际读取执行数据并统计 1056 个自有可执行类，纳入未加载代码，仅沿用 jOOQ 生成类排除；整体、全部包及既有独立类门禁通过，覆盖率产物存在性检查通过。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| 后端整体 | 96.5670% | 91.8531% |
| kb | 97.2588% | 91.8455% |
| report.review | 94.4471% | 91.4046% |
| ai.migration.executor | 92.0188% | 91.4062% |

本轮只复验当前版本的完整默认单元和覆盖率，没有重跑 PostgreSQL 性能、真实 Agent 或完整 Compose；上文对应记录仍是 12 月 4 日的验收事实，不冒充本轮结果。初次禁网运行因镜像未缓存 Maven clean 插件，在测试开始前失败；经用户允许，独立测试网络可联网下载依赖后通过。未连接现有数据库、远程环境或用户测试资源。

本轮同步修正文档中的工具归档链接，清理六份文档末尾多余空行；没有修改业务逻辑。严格 change 校验和暂存空白检查通过。最终报告为 `unit-resumed.log`、`coverage.json`、`jacoco/index.html`、`surefire-reports/`；所有本次测试容器、专用网络和测试镜像均已删除。该后端 change 本轮只提交，尚未执行 sync/archive。

## 2026-12-09 规范同步与归档

本轮将三份 delta 同步至后端主规格，保留既有无关场景，并将遗留 KB 人工纳入表述统一为自动候选准入、报告草稿人工处置。24/24 任务完成，归档目录为 2026-12-09-fix-kb-finding-consumption-semantics；修正归档层级变化后的工具提案与私有验收证据链接。

本轮仅修改规范文档，执行 change 与三份主规格的严格校验、链接检查及 Git 空白检查；不重复运行单元测试或 Compose，不将前述历史覆盖率和性能结果作为本轮新执行结果。覆盖率对本轮纯文档修改不适用；私有验收证据不纳入提交。
