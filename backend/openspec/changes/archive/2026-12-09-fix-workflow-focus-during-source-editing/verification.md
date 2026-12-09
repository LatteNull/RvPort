# 实施与验收记录

日期：2026-12-08。工作目录：仓库根 `D:/projects/RvPort`；OpenSpec 根：`backend`。分支保持 `dev`，基于 `2a01aeff6b25a4aea67090c90465b2a1a2ca9e56`。仅修改后端源码、测试及文档；未改前端、工具、远程环境或用户测试环境。未提交、推送、同步主规格或归档。

## 实现与边界

- `SourceBaselineEligibility.preservesResults` 区分结果读取资格和 READY 执行门禁。可信 head=baseline 的 EDITING 保留当前基线结果。
- `SourceWorkflowGate`、`WorkflowRecommendationPolicy` 在有效当前迁移排队、领取租约前或自身编辑期间推荐 ai-migration；有效扫描、报告和清单摘要保留，冲突任务仍禁止。人工编辑或终态待释放导航 manual，不伪造运行状态。
- `SourceAnalysisFacts`、`ReportReviewGenerationService` 使 latest/readiness 与 overview 一致；真实源码、Context、草稿变化继续按域失效。
- `CurrentFixListResolver.forWorkspace` 统一 overview/readiness/latest 的清单资格。报告控制器两项读取使用只读 REPEATABLE_READ，报告事实与清单不混用不同快照。
- 复用现有严格迁移身份查询、发布记录、终态清理、恢复和 SSE。实际不同项目提交登记后才表达候选；编辑/恢复中不可确认。未改迁移输入规则、数据库状态枚举、个人模型绑定及构建验证→自动化测试顺序。

对接文件：[接口契约](interface-contract.md)、[公开状态说明](../../../../docs/source-update-workflow-state-consistency.zh-CN.md)、[六组实际字段夹具](../../../../docs/fixtures/workflow-source-editing.json)。夹具不是完整响应 schema；普通响应中 DONE 与 canStart=false 可同时成立。

## 单元测试与覆盖率

先在独立容器覆盖旧 SourceWorkflowGate，回归 `editingWithoutPublishedCommitKeepsBaselineResultsAndMigrationFocus` 精确失败：期望 ai-migration、实际 assets（1 测试、1 断言失败、0 执行错误）。修复后使用最终完整源码运行默认入口，未以定向测试替代默认套件。

```powershell
docker buildx build --builder rvport-local-builder --load --target unit-test -t rvport-workflow-editing-unit:local -f backend/Dockerfile .
docker create --name rvport-workflow-editing-unit-final --memory=6g --cpus=2 -e MAVEN_OPTS="-Xmx1536m -XX:ActiveProcessorCount=2" rvport-workflow-editing-unit:local
docker cp backend/src/. rvport-workflow-editing-unit-final:/workspace/backend/src/
docker start -a rvport-workflow-editing-unit-final
```

镜像入口为 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify`。显式复制完整当前 src 后执行 clean，避免旧镜像源码/报告替代验证。最终 **BUILD SUCCESS；2813 个测试，0 失败、0 错误、18 个既有 opt-in 测试跳过，实际执行 2795 个**。

| 范围 | 行：命中/总数 | 行覆盖率 | 分支：命中/总数 | 分支覆盖率 |
|---|---:|---:|---:|---:|
| 后端整体 | 29630/30668 | 96.615% | 14490/15770 | 91.883% |
| cn.rvport.backend.ai.migration | 2041/2140 | 95.374% | 1057/1154 | 91.594% |
| cn.rvport.backend.project | 525/532 | 98.684% | 251/265 | 94.717% |
| cn.rvport.backend.source.baseline | 1683/1712 | 98.306% | 1361/1494 | 91.098% |
| cn.rvport.backend.report.review | 2025/2131 | 95.026% | 1759/1920 | 91.615% |

JaCoCo 纳入全部 1056 个自有类，包含未加载源码；仅沿用既有生成 jOOQ 代码排除，第三方依赖不属于自有统计范围。未缩小包范围、添加业务排除或降低门槛。本表均无零分母。真实 PostgreSQL opt-in 测试另跑，不混入默认覆盖率。

在专用 checks 容器暂移 jacoco.exec / jacoco.xml，分别运行既有 Maven antrun 覆盖率产物门禁：缺 exec 退出 1、缺 XML 退出 1，两者恢复退出 0。最终报告保留在私有 `.migration-reports/workflow-editing-1208/coverage-release/`（XML/HTML）、`jacoco-release.exec`、`unit-reports-release/`、`unit-release.log`；负向门禁见 `gates.json` 和对应日志。

数据库专项命令：`docker exec rvport-workflow-editing-checks sh /tmp/run-db.sh`；脚本只加载本次私有数据库配置并执行 `mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository -Dtest=SourceWorkflowQueryDatabaseTests,SourceBaselineLargeQueryTests test`。最终 **2 测试、0 失败、0 错误、0 跳过**。覆盖历史/当前运行、最新失败、报告/投影替换、会话过期、actor/kind/task/attempt/version/generation 不匹配和任务终态；事务回滚不污染 HTTP 夹具。初次 env 换行导致跳过，修正容器内 LF 后重跑并核实实际执行数，未把跳过算通过。

## 完整独立 Compose

本次项目 `rvport-workflow-editing-1208`，数据库 `workflow_editing_acceptance`；独立 infra/executor 网络、6 个项目卷和执行器目录 `/var/lib/rvport/workflow-editing-1208`。所有端口通过 override 清空，专用客户端访问服务网络。API/Worker 各 2 CPU、3 GiB，数据库 1 CPU、1 GiB，执行器 1 CPU、1 GiB；只用合成项目及本地可控模型，未连接真实模型/SSH。

```powershell
docker network create rvport-workflow-editing-1208-infra
docker network create rvport-workflow-editing-executor
docker compose --env-file .migration-reports/workflow-editing-1208/compose.env -p rvport-workflow-editing-1208 -f docker-compose.yml -f .migration-reports/workflow-editing-1208/compose.override.yml --parallel 1 build --builder rvport-local-builder --build-arg APT_URI=http://mirrors.aliyun.com/ubuntu --build-arg PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple
docker compose --env-file .migration-reports/workflow-editing-1208/compose.env -p rvport-workflow-editing-1208 -f docker-compose.yml -f .migration-reports/workflow-editing-1208/compose.override.yml up -d --wait
```

最终完整构建、一次 up --wait 均退出 0。API、前端、PostgreSQL、Redis、RabbitMQ、MinIO healthy；Worker 运行、注册并实际消费任务，执行器自检退出 0。前端 HTTP 200、后端 health UP。最终后端镜像配置 SHA 为 `4469da9ac16eca3cb85319f9752ac30f5d3869d8c439ed86a43b6d4fd5b676c6`。使用同一后端镜像启动 API/Worker；最终日志为 `compose-build-release.log`、`compose-up-release.log`、`compose-health-final.json`。早期 external 网络未创建导致启动失败，补建本次专用网络后通过；没有复用用户部署网络。

## 真实生命周期与失败恢复

| 场景 | 实际断言及证据 |
|---|---|
| 排队、RUNNING 未领取租约 | READY、不提示新基线、推荐 ai-migration；后者通过独立数据库控制极短时序窗口，观察后恢复 QUEUED 让真实 Worker 消费，不声称捕获了未控制的自然竞态 |
| 实际执行器 EDITING | 项目 head=baseline，assets/KB/report 保持 DONE，报告及清单摘要不变，推荐 ai-migration，四类分析直接新建返回 409；真实隔离执行器执行受控模型工具调用 |
| 人工编辑和终态待释放 | 推荐 manual、不伪造 AI RUNNING、不提示确认；终态租约由既有后台清理后恢复 READY |
| 无变化、失败、取消 | 均只有初始 1 个项目提交，无提交事件/候选。NO_CHANGES 产生合法第五来源后原报告确实 STALE，推荐重新评估，未错误保留旧 Context |
| 真实发布及确认 | 新增恰好 1 个项目提交，BASELINE_PENDING 推荐 assets；确认后旧 KB 按原规则失效，历史报告和修复 diff 保留 |
| 既有候选上编辑 | EDITING 中 head!=baseline 继续提示原候选/禁止确认，不能按纯租约路径保留旧当前结果 |
| 发布后故障/恢复 | 仅在本次裸仓库创建 managed.lock 注入 ref 失败；登记后 RECOVERY_REQUIRED 保留候选并禁确认；移除锁，幂等重放/后台恢复进入 BASELINE_PENDING，无重复提交 |
| AI 发布后任务失败 | 实际 AI 运行三次尝试最终 FAILED；已登记提交仍保留。解除 ref 锁后恢复可确认，任务仍 FAILED；模型请求恢复前后均为 2，提交数均为 2（初始+新提交），未重跑模型 |
| 已确认非空清单 | 纯编辑 overview/readiness/latest 均保留 available=true；实际发布后均为 unavailable / REPORT_CONTEXT_CHANGED，不产生接口互相矛盾 |
| 并发读取 | 8 次人工领取/释放与 100 次 overview、100 次 readiness 并发；工作区版本单调、每次为完整旧/新快照 |
| SSE | 7 个项目验证 source.workspace.updated / source.commit.updated / source.baseline.updated；断线重放、重复游标、回退旧游标后重新查询一致，查询不写状态 |
| 权限与历史 | 无个人模型的其他超级管理员看到相同运行焦点/摘要；无项目权限账号读取与 SSE 返回 404、管理接口 403；确认基线后原报告、运行历史/产物 diff 和固定提交 diff 可读 |
| 其他流程 | 无 x86 产物实际执行内存序和浮点分析均 SUCCEEDED/CURRENT；依赖分析仍拒绝无 x86 输入，构建/测试前置未放开；正常报告成功。构建成功后自动测试的顺序由默认单测覆盖，不调用真实 SSH |

公开夹具仅导出字段截取；详细响应、受控模型、故障注入脚本及日志保存私有 `lifecycle-final/` 和各 phase 日志。API 日志无未解释业务异常；Worker 中 AI_MIGRATION_OUTPUT_INVALID、SOURCE_WORKSPACE_RECOVERY_REQUIRED 均来自本次明确的故障注入，另有既有 JVM native-access 提示。

## 大数据量与查询回归

有两组独立数据，不混淆：

1. PostgreSQL 专项：828 条，56,392,518 字节逻辑快照。轻量继承 P95 18.35 ms，迁移 count 0.70 ms、items 9.84 ms。遗留逐条快照提取的诊断 SQL 约 30.1 秒，仅作为历史错误查询对照，不冒充本次修改前 HEAD。
2. 真实 HTTP：828 条扫描证据，证据正文 63,324,876 字节；实际生成报告 manifest 195,949,658 字节，普通报告约 20.53 秒完成。使用同库同配置、相同 API CPU/内存，对比 HEAD 原类 jar 与最终源码 jar，各接口各 12 次请求。

| 接口 | 修改前中位/最大 ms | 修改后中位/最大 ms | 最大响应字节 |
|---|---:|---:|---:|
| overview | 61.43 / 308.00 | 34.98 / 43.13 | 6607 |
| reports/evaluation/readiness | 1010.19 / 1620.45 | 1097.11 / 1525.44 | 14711 |

均低于既有 5 秒验收上限；这是本地小样本回归，缓存/调度影响未消除，不声明吞吐提升。readiness 中位约增加 8.6%，最大值未增加，未出现数量级退化。

pg_stat_statements 采集两个批次：相同业务读取 38 类、984 次调用、30360 行。继承查询每次仅 1 条 SQL 返回 828 个轻量身份/人工决定记录（12 次=9936 行），本次没有新增全量展示正文或逐条 manifest 提取、源码目录/diff 读取和 N+1。保留既有轻量查询是继承计算所需，不将“无全量条目读取”误解成不允许读取任何身份行；任务 5.7 已明确这一边界。后台管理查询不算请求业务 SQL。证据为 `sql-before.csv`、`sql-after.csv`、`perf-before.log`、`perf-after.log`、`large-report-size.csv`、`sql-performance.json`。

## 文档、资源与交付

所有原始证据保存在私有目录 `.migration-reports/workflow-editing-1208/`；只提交无凭据的中文验收摘要和合成公开字段夹具。清理记录完成后补充下文；本次不更新用户测试容器。

清理已完成：先导出最终证据，再删除专用 checks/model/旧版对照 API/旧版构建/单测容器，执行上述独立 Compose 配置的 `down -v --remove-orphans`。随后仅挂载本次 `/var/lib/rvport/workflow-editing-1208`，清空执行器遗留目录；移除本次 2 个网络、6 个卷和 5 个验收镜像标签。未执行全局 prune，保留公共基础镜像和共享构建缓存。最终按本次前缀/Compose 标签核对容器、网络、卷、镜像均为 0，动态执行器亦无残留。用户 API/Worker 的容器 ID、启动时间、镜像与验收前完全一致。

清理实际命令及结果分别见私有 `cleanup-helpers.log`、`cleanup-compose.log`、`cleanup-bind.log`、`cleanup-networks.log`、`cleanup-images.log`、`cleanup-final.json`。OpenSpec strict 校验、相对 Markdown 链接检查及 6 组 JSON 解析均通过。35 项任务已完成；下一阶段为用户授权后的 specs sync 和 archive，不自动执行。

## 2026-12-09 提交前快照复验与归档

提交前以独立 Git 候选 tree `71e54bf5408a75ee93451b33ac281efcfe785cc0` 导出后端及实际依赖工具输入，执行 `git -c core.autocrlf=false archive`，通过 tar 标准输入构建 `rvport-workflow-editing-commit-unit:1209` 的 unit-test target；未修改工作区换行。容器内 2812 个实际输入文件的 Git blob 哈希全部与候选 tree 一致。复验镜像为 `sha256:a1c62bb4a6422b609d5ce86d152f2d09c198bb1e0276a182767750e8227cb4bc`。

以 6 GiB、2 CPU 和 `MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2` 执行默认 clean verify：2813 测试，0 失败、0 错误、18 个既有 opt-in 跳过，BUILD SUCCESS。整体行 29629/30668（96.612%），分支 14490/15770（91.883%）；ai.migration 行 95.374%、分支 91.508%，project 行 98.684%、分支 94.717%，source.baseline 行 98.306%、分支 91.098%，report.review 行 95.026%、分支 91.615%。统计范围及排除与前述一致，所有门槛通过。

证据位于私有 `.migration-reports/workflow-editing-commit-1209/`：candidate-tree.txt、input-blobs.txt、input-verification.log、build.stderr.log、unit.log、unit-reports、coverage（XML/HTML）、jacoco.exec。同期上游合并未修改后端、工具或根 Compose；完整独立 Compose 生命周期使用前述已通过证据，本次不冒充重新执行。候选复验后仅同步主规格、移动归档目录及补充文档，已测试的可执行代码与测试输入保持不变。

按用户后续授权，2026-12-09 同步 ai-migration-runtime、source-repair-publication、workflow-mainline-recommendation，并归档为 `2026-12-09-fix-workflow-focus-during-source-editing`；前面的“未同步/未归档”和下一阶段说明是原验收时点记录。暂存检查报告的三处文档末尾多余空行已清理，未改其他格式或源码行为。

提交前复验完成后，专用单测容器与镜像已删除；用户本地测试服务保持运行。仓库中的各级 .migration-reports 为未暂存私有数据，本次明确排除，不推送。
