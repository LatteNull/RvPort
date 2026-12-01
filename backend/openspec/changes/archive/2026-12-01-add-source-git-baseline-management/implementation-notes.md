# 实施验证记录

状态：实现和验证已完成。最终结果以 [独立本地验收结果](acceptance-results.md) 为准：2593 项 Java 单测、219 项 Python 单测通过，整体和受影响模块行/分支达到 90%；完整 Compose、固定技能版本动态执行器及 828 项跨 Worker 重启的 Agent 复核通过。尚未 sync、归档、提交或推送。

以下保留分阶段历史记录，其中“最终”“待完成”和失败描述仅表示当时状态，不能替代上述最终验收记录。

## 中间验证进度（2026-11-30，历史记录）

最终单测镜像 `rvport-source-baseline-unit:final`（`sha256:096fd4f38f013a265c45f85a97545afa36749fc74adbc07e56666ee7cad60994`）已从当前 `backend/Dockerfile --target unit-test` 重建。显式启用全部数据库用例后，2586 项 Java 单测全部通过、0 跳过，1032 个自有 JaCoCo 类，整体行 28661/29679（96.57%）、分支 13705/15003（91.3484%），全部包门槛通过。仅排除 jOOQ 生成代码，未加载自有源码完整性检查通过。

Python 设置工具模块路径后 219 项通过，生产脚本行/分支分别为 98.12%/96.08%；本次新增本地模型夹具另外核对 43/44 行（97.73%）、14/15 分支（93.33%），未排除其自有分支。异步工具仅在实际完成后返回 DONE，未完成时轮询，工具失败不伪造成功。

本轮命令（均从根目录调用 Docker，测试容器限制 6 GiB/2 CPU）：

```powershell
docker --context default buildx build --builder default --load --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-source-baseline-unit:final -f backend/Dockerfile .
docker exec rvport-source-baseline-unit-final python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/source-baseline-coverage-start.json
docker exec rvport-source-baseline-unit-final mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-source-baseline-unit-final python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-source-baseline-unit-final python3 -m coverage json -o /tmp/source-baseline-python.json
docker exec rvport-source-baseline-unit-final python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/source-baseline-coverage-start.json --python-json /tmp/source-baseline-python.json
docker exec rvport-source-baseline-unit-final python3 /tmp/gate-negatives.py
```

验收容器显式启用 `RVPORT_SOURCE_BASELINE_DB_TEST`、`RVPORT_AI_MIGRATION_DB_TEST`、`RVPORT_MIGRATION_TEST_ENABLED`、`RVPORT_SOURCE_BASELINE_LARGE_TEST`、`RVPORT_REPORT_REVIEW_DB_TEST`；数据库只连接独立 `rvport-source-baseline-db`。最终证据为 `full-verify-final.log`、`unit-final-reports/`、`java-coverage-final/`、`jacoco-final.exec`、`python-final.log`、`python-coverage-final.json`、`fixture-coverage-final.json`、`coverage-verification-final.json`、`coverage-negative-final.json`。

完整 Compose 原始构建因 GitHub LLVM 下载连接反复中断失败；独立验收 Dockerfile 复用经 SHA-256 校验且与当前固定值相同的第三方 bundle 和已有系统依赖层，保留当前依赖安装/锁校验，并清空旧业务/工具目录后重新编译当前 Java 与 C++/Python 工具源码。此构建替代方式记录在忽略目录的 `backend-acceptance.Dockerfile` 和 `compose-build-backend-dependencies.log`；不能据此声称外网从零下载路径已通过。尚未完成完整 Compose 启动和业务验收。

- 第 7 次全量 `clean verify`：2586 项，0 失败、0 错误、4 项数据库条件跳过；随后显式启用对应数据库测试，4 项均通过。最终镜像运行将统一启用全部数据库条件，不以分批结果替代最终运行。
- 全量 JaCoCo 比例、当前源码指纹、实际 exec/XML 及未加载类完整性门禁通过；上一轮相同生产源码整体行覆盖率 96.54%、分支 91.35%，所有受影响包均达到 90%。第 7 轮精确计数见 `coverage-verification-7.json`。独立复制件的缺失/空 exec、缺失/空 XML、低行与低分支 6 个反例均按预期非零退出。
- 当前 Python 单测 218 项通过；生产资源脚本行 1515/1544（98.12%）、分支 637/663（96.08%）。本地模型夹具另有独立单测及覆盖率，不能用 Java 指标替代。
- 真实 PostgreSQL 中构造 828 项、56,392,518 字节 manifest，原展示证据提取 SQL 为 37,815.984 ms；轻量继承查询 20 次 p95 30.242 ms，迁移项 10.879 ms、资格计数 1.685 ms。捕获实际仓储 SQL 的 EXPLAIN 显示轻量继承 3.804 ms，未提取 manifest。此为 SQL 层证据，完整 HTTP readiness 和 Agent 大输入验收仍待完成。
- 已补充工作区当前 `analysisChain` 摘要，供页面刷新后恢复链状态；返回公开身份/状态，不回传模型快照。验证构建任务可读取已确认旧基线、不能绕过门禁读取未确认候选。
- 当前源码前端及 MinIO 镜像已构建；后端完整构建仍在下载固定第三方依赖。动态执行器真实 CLI 单层验证通过，API→Worker→执行器→项目发布仍待验证。

证据目录均为仓库忽略目录 `.migration-reports/source-baseline/`，其中 `full-verify-7.log`、`coverage-verification-7.json`、`coverage-negative-7.json`、`large-query-7.json`、`report-delivery-db.log` 记录实际结果。下文为分阶段历史记录，早期失败/未完成状态不代表最新结果，也不代表全部验收已完成。

## 当前进度（2026-11-30，以下历史记录不能代替最终验收）

- 真实迁移编排已接入项目 Git 发布、已校验结果恢复、版本化制品、向前 AI_REVERT、第五类报告来源和迁移投影协调。schema 当前为 126 个 changeset，独立 PostgreSQL 的迁移和发布恢复用例已通过。
- 新增扫描发布身份事实与 latest 门禁：旧输入仍可保留历史结果，候选更新或编辑期间不能作为当前可用结果。latest 的 `sourceWorkspace` 只含公开状态；不暴露内部目录。
- 本轮定向验证分别为 95、216、142、12、35 和 42 项通过，其中 142 项那一轮有 1 项数据库测试未启用，其余这些定向轮次无跳过。这些是不同源码时点的验证轮次，不相加充当最终全量测试数。
- 当前源码较早的一次全量 clean verify：单测通过，但覆盖率门禁失败。整体行 96.12%、分支 89.30%；当时 source/baseline、ai/migration、executor 等分支尚未达到 90%。后续已补充边界测试，增量统计仅用于诊断，须重新 clean verify 消除不同 class 字节码造成的统计差异。
- Python 原有全范围 213 项通过，行 98.12%、分支 96.08%。新增本地模型夹具 4 项通过，34 个语句覆盖 33、14 个分支覆盖 13；最终需连同全部当前源码重跑并导出结果。
- 动态执行器镜像已按当前 Dockerfile 独立构建，真实 Pi CLI 为 0.73.0；修正入口脚本 Windows 检出导致 Linux shebang 无法执行的问题，在镜像中规范化并验证缺配置启动错误。当前镜像 ID：`sha256:11f5d36837b4c0687f53d3a5d102c6ee1447a423cfdb495e1c85e76d756bf964`。
- 实际 Pi CLI 配合隔离网络内本地确定性模型已返回 DONE，修改候选源码并生成结果。执行器内 input/baseline 写入失败、Git/socket/后端主密钥不可见；Docker inspect 确认 1 GiB、1 CPU、128 PID、cap-drop ALL、no-new-privileges。这只是执行器层验收，不能替代后端 API→Worker→发布、取消和恢复的完整验收。
- 独立 Compose 前端已从当前源码构建。MinIO 镜像层下载曾停滞，取消后重试已进入依赖编译；后端完整构建、全部默认服务一次 up --wait、828 项/52.8 MB 性能和最终大数据量执行验收仍待完成。
- 回滚状态匹配改用 Git NUL 分隔原始路径，规范化 `./` 与路径分隔符，避免中文路径或别名误报 NOT_MIGRATED；无法确定的路径保持 MIGRATION_PENDING。相关 42 项定向回归通过。

实际日志、当前导出的覆盖率、独立 Compose 配置和执行器隔离证据保存在仓库忽略目录 `.migration-reports/source-baseline/`。这些资源未连接已有部署数据库、真实模型或远程 SSH。尚未提交、推送或归档。

## 2026-11-30：基础模型与轻量查询

- 分支保持 `dev`。本 change 的代码修改限于后端；仓库已有 README/其他文档改动不属于本轮。
- `0142-source-git-baseline.sql` 在独立 PostgreSQL 18.4 验证空库完整迁移及重复迁移；验证提交与 revision 组合外键、单写入者、链步骤唯一性。历史项目不自动创建 workspace。
- 新仓储使用参数化 jOOQ plain SQL，不引用新增生成类型，因此此批不需要新增 jOOQ 生成文件；不在宿主机运行代码生成。
- 独立测试网络：`rvport-source-baseline-validation`；数据库：`rvport-source-baseline-db`；单测容器：`rvport-source-baseline-unit-work`。未连接现有部署数据库、远程 SSH 或真实模型。
- 当前源码复制进测试容器后，77 项定向单测通过，0 失败、0 跳过。此前失败夹具已修正；不能将这次定向结果视为全量覆盖率达标。
- `SourceBaselineMigrationTests` 独立运行通过。后续 schema 修改需要在独立数据库重新验证。

基础镜像命令（仓库根目录）：

```powershell
docker build --target unit-test -t rvport-source-baseline-unit:local -f backend/Dockerfile .
docker cp backend/src rvport-source-baseline-unit-work:/workspace/backend/
docker exec rvport-source-baseline-unit-work mvn -B -o -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' test '-Dtest=cn.rvport.backend.source.baseline.*Tests,ReviewWorkspaceRepositoryTests,ReportReviewGenerationServiceTests,ReportSourceSnapshotTests,AiMigrationReportInputTests,MigrationStatusWritebackTests'
```

测试输出目前保存在该独立容器 `/workspace/backend/target/surefire-reports`。最终须基于最终源码执行 `clean verify`、导出报告并补充完整验收信息。

## 2026-11-30：导入、人工保存、门禁和自动链

已接入的业务路径：

- 首次 Git/ARCHIVE 导入建立受管理提交；后续导入通过独占会话发布候选，不自动改变基线，旧 activate 入口返回冲突。
- 人工会话、多文件保存、可恢复发布、手动确认及 NONE/KB_STANDARD/KB_AI_ENHANCED 选择；提交与基线分别发送项目事件。
- TaskService 创建时冻结源码身份，Worker 执行前复检；四类扫描、新报告及 AI 迁移创建必须使用稳定基线。报告发布再次验证任务身份与自动链 reportGuard。
- overview 附加源码摘要，非 READY 推荐源码管理；固定提交文件树、分段源码及明确提交对的 diff 供修复代码框读取。
- 持久自动链登记 KB/报告步骤，确认者身份不变；AI 报告使用确认时冻结的个人 profile/runtime，而非稍后改变的阶段绑定。
- 报告继承及迁移输入使用轻量查询；AI 迁移允许没有 KB 记录的有效报告，运行直接保存源码 revision，旧记录从 KB 回退读取。
- 运行级 Git 重试复检固定输入与 baseline，不重置 source 半成品；旧输出必须清除，防止成功退出却复用旧结果。

定向验证：

1. 基线模块、真实 PostgreSQL 迁移、报告创建和真实 Git 迁移重试共 120 项通过，0 失败、0 跳过。真实数据库测试发现夹具 tasks.input_snapshot 漏填，补齐后通过。
2. 六类任务门禁、AI 迁移服务/仓储/真实 Git、报告冻结模型共 60 项通过，0 失败、0 跳过。命令为下列 `docker exec`，仅复制源码进行增量定向验证；最终仍须重新构建镜像并执行全量 clean verify。

```powershell
docker exec rvport-source-baseline-unit-work mvn -B -o -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' '-Dtest=SourceTaskGateTests,AiMigrationServiceTests,AiMigrationRepositoryTests,AiMigrationGitRuntimeTests,ReportReviewGenerationServiceTests' test
```

尚未完成：真实 AI 修复结果到项目 Git 的发布/恢复、运行回滚与第五类来源及迁移状态协调，Agent v2 按需读取与累计预算，完整权限/并发矩阵和大数据量性能验收；创建/执行门禁已接入不代表这些剩余路径完成。整体和受影响模块覆盖率尚未验收，完整 Compose 与动态执行器验收尚未执行。

## 2026-11-30：运行 Git、租约与 Agent 文件协议

- 运行 Git 的 soft 回滚 marker 改为 commit-tree，只记录当前 HEAD 的树，不把保留在暂存区/工作区的内容重新提交。soft/working-tree 回滚不回写生效迁移状态。项目级 AI_REVERT 与制品版本化仍未完成。
- 新增运行/项目提交映射仓储，绑定发布操作、源码树、运行提交、结果版本及制品版本；独立 PostgreSQL 验证重放和跨项目拒绝。真实 AI 发布调用链尚未接入，不将仓储完成视为闭环完成。
- Worker 心跳延长实际 task/attempt 的有效租约，过期清理逐会话隔离失败。回滚/映射定向 33 项及租约定向 7 项通过。
- 报告执行投影升级为 report-ai-review.v2：稳定条数分批、完整证据流式写入、每个 run 公共事实仅存一次、固定源码每次任务物化一次。读取器使用随任务打包的纯 JDK jar，不增加服务或修改工具源码。
- 原 JSON 字节流按 UTF-8 安全边界分页，提供全长、偏移和原文 hash；4096 字节块哈希索引确保分页只校验相关块而不重复读取完整大对象，串联 content 可无损重建原 JSON。源码按绝对行区间读取，最多 500 行，超长行继续使用字节游标。
- 新增受控配置 rvport.report-ai-review，配额不允许客户端调高；统计实际文件和输出预留，执行中监测包括 .runtime 在内的磁盘增长。readiness 只使用已有候选条数，不展开旧报告大快照，空间状态明确为 UNKNOWN。
- 累计执行预算归属 task，跨 attempt/plan 保留；启动前预占本批超时上限，正常结束释放未使用部分，丢失 attempt/崩溃保留预占量，避免无限恢复重置预算。尚需真实执行器验收及精确区分代理排队时间的最终审查。
- 确定性输入/输出/资源错误带双语诊断，并保留到报告失败记录和 TaskExecutionException；Worker 不自动重试这些错误。超时/暂时执行失败可在剩余预算下重试。
- 最新报告/读取器/预算/真实 PostgreSQL 定向共 74 项通过，0 失败、0 跳过；之后源码行区间读取的小幅补充仍需重新运行。当前数据库共 124 个 changeset。
- 较早源码快照的一次全量单测：2349 项、0 失败、0 错误、12 跳过。中间 JaCoCo 诊断：整体行 96.19%、分支 90.17%；新增 source/baseline 分支 76.54%，未达标。此统计早于本轮 Agent 改动，不能作为最终验收或覆盖率达标证据。

仍须继续真实 AI 发布/回滚、第五类来源与状态协调，补全权限和故障矩阵、全量最终 clean verify 及所有受影响模块覆盖率、完整独立 Compose/动态执行器和大数据量验收。没有连接远程环境，也没有提交或推送。
