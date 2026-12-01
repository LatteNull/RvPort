# 独立本地验收结果

日期：2026-11-30。当前分支 `dev`；只修改后端。未连接远程 dev/test、真实 SSH 或真实模型，未提交、推送或归档。本文的最终结果优先于 `implementation-notes.md` 中按时间记录的中间结果；失败实验保留在忽略目录，不能算作通过。

## 单元测试与覆盖率

最终代码镜像 `rvport-source-baseline-unit:complete`：`sha256:0befac79202efec869dcad2b2e3fde0a66af847582e32a0b63c03a855317660f`。从当前 `backend/Dockerfile` 的 unit-test 阶段构建，独立容器 6 GiB / 2 CPU，JVM 1536 MiB / 2 CPU。Java 全量 `clean verify`：**2593 项、0 失败、0 错误、0 跳过**。

| 范围 | 行 | 分支 |
|---|---:|---:|
| 全部自有 Java | 28693/29711，96.57% | 13719/15017，91.36% |
| source/baseline | 98.15% | 90.22% |
| source | 94.51% | 90.34% |
| source/runtime | 93.99% | 96.72% |
| source/archive | 90.48% | 90.15% |
| source/deploy | 96.30% | 92.57% |
| ai/migration | 96.37% | 90.76% |
| ai/migration/executor | 95.55% | 95.22% |
| report/review | 94.91% | 90.05% |
| report | 96.97% | 91.27% |
| worker | 96.85% | 92.08% |
| task | 96.41% | 90.26% |
| workflow | 94.78% | 90.28% |
| project | 98.70% | 94.35% |
| project/runtime | 99.39% | 92.31% |
| analysis | 96.99% | 93.08% |
| dependency | 96.35% | 90.56% |
| dependency/autofix | 99.33% | 90.49% |
| kb | 97.41% | 91.67% |
| kb/runtime | 97.17% | 92.77% |
| 自有 Python 生产脚本 | 1515/1544，98.12% | 637/663，96.08% |
| 新增本地模型夹具 | 43/44，97.73% | 14/15，93.33% |

所有有可执行指令的 Java 包均执行 90% 行/分支门禁，表中列出主要受影响包；完整逐包计数见 `coverage-verification-complete.json`。JaCoCo 实际采集 1032 个类，校验当前编译类、未加载源码、exec/XML 非空、报告时间和源码/测试指纹。只排除 jOOQ 自动生成代码；没有排除自有业务逻辑。无可测分支的纯类型不虚构分支比例。

Python **219 项通过**；统计 `src/main/resources/analysis`、`bitcode`、`agentruntime` 和 `agent-cli` 全部自有 Python，第三方 node_modules 不计。新增模型夹具另运行 6 项定向单测和完整文件覆盖率。缺 exec、空 exec、缺 XML、空 XML、低行覆盖率、低分支覆盖率 6 个隔离反例均退出 1；没有修改正式通过报告。

核心命令（从仓库根执行，数据库环境变量仅连接专用测试库）：

```powershell
docker --context default buildx build --builder default --load --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-source-baseline-unit:complete -f backend/Dockerfile .
docker exec rvport-source-baseline-unit-complete python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/source-baseline-coverage-start.json
docker exec rvport-source-baseline-unit-complete mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-source-baseline-unit-complete python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-source-baseline-unit-complete python3 -m coverage json -o /tmp/source-baseline-python.json
docker exec rvport-source-baseline-unit-complete python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/source-baseline-coverage-start.json --python-json /tmp/source-baseline-python.json
docker exec rvport-source-baseline-unit-complete python3 /tmp/gate-negatives.py
```

实际报告位于根目录忽略路径 `.migration-reports/source-baseline/`：`full-verify-complete.log`、`unit-complete-reports/`、`java-coverage-complete/`、`jacoco-complete.exec`、`python-complete.log`、`python-coverage-complete.json`、`fixture-coverage-complete.json`、`coverage-verification-complete.json`、`coverage-negative-complete.json`。测试库迁移 126 个 changeset；本轮显式开启全部适用的独立数据库条件测试。

## Compose 与构建边界

专用 Compose project 为 `rvport-source-baseline-acceptance`，网络、卷、端口、账号及工作区均独立。API/Worker、PostgreSQL、RabbitMQ、Redis、MinIO、frontend 全部默认服务参与。前端仅按现有源码构建和启动，没有修改前端文件，也不声称旧页面已经适配新 API。

最终后端运行镜像：`sha256:91f74092a6350ac249e9fd84794c2526d6c17bb08e4650eb4897d787a8b33b49`。API 2 GiB/2 CPU，Worker 4 GiB/2 CPU，其余服务均配置独立上限；编译 JVM 1536 MiB/2 CPU，C++ 并发 2。默认 builder 未单独声明 cgroup 内存上限，不能把编译参数描述为 builder 整体资源限制。

```powershell
docker --context default compose --parallel 1 --env-file .migration-reports/source-baseline/compose.env -f docker-compose.yml -f .migration-reports/source-baseline/compose.override.yml build --builder default
docker --context default compose --env-file .migration-reports/source-baseline/compose.env -f docker-compose.yml -f .migration-reports/source-baseline/compose.override.yml up -d --wait --wait-timeout 180
```

两条命令均成功，记录为 `compose-full-build-complete.log`、`compose-full-up-complete.log`。六个带 healthcheck 的服务均 healthy；backend-worker 无独立 healthcheck，为 running，结合心跳注册和实际任务验证。最终启动日志未见 ERROR，保留 Java/Netty native-access 提示。故障注入期间出现的预期中断和连接异常单独保留，不据此宣称所有历史日志没有异常。

外部 LLVM bundle 下载多次中断，因此本地验收使用忽略目录中的 `backend-acceptance.Dockerfile`。它复用已缓存且 SHA-256 与当前固定值一致的第三方 LLVM bundle、系统依赖层和完整锁校验通过的 Node 依赖；删除旧业务目录和工具产物后，重新编译当前 Java/C++/Python 源码。LLVM bundle SHA 为 `b456e58a78fc48d9f0cf3d767762840baf0346806f71d399d1dfffff58c5b489`。这验证当前源码构建与运行，**不证明从零下载全部外部依赖的网络路径可用**。没有修改产品 Dockerfile 来绕过下载校验。

`RVPORT_AI_WORKSPACE_HOST_DIR` 指向专用宿主目录；Worker 的 host root 使用 Docker Desktop 对应的 `/run/desktop/mnt/host/d/...`，已验证实际映射。同一源码可以在 API、Worker、动态执行器间按固定身份读取。Worker 的 Docker socket 没有传入执行器。

## 功能与故障矩阵

下表明确验证层级。HTTP 为真实 API→Worker；执行器为当前独立镜像加本地模型。单元/事务故障注入不冒充操作系统崩溃；真实重启、中断、取消另列。

| 矩阵 | 实际验证与证据 |
|---|---|
| F01–F03 | HTTP Git 实际 SHA 导入、ARCHIVE 初始提交、真实 AI B+人工 C；base=A/head=C/pending=2；`http-flow.log`、`extra-flow.log` |
| F04–F06 | Import/Publication/ManagedSourceGit 单测：无变化、完整树删除、快进/分叉、activate 拒绝；HTTP Git 快进与候选保留 |
| F07–F09 | HTTP 三种确认、四类扫描拒绝、报告 readiness 门禁；Eligibility/TaskGate/Readiness 表驱动单测补齐所有状态和可选 x86 |
| F10–F11 | TaskGate/ReportPublicationGuard 单测：排队后输入过期、发布时身份变化、旧结果仅保留历史 |
| F12–F15 | HTTP KB_STANDARD/KB_AI_ENHANCED 两条链成功；Chain/Confirmation/Report 单测覆盖零发现、失败、个人配置预检和不降级 |
| F16–F18 | Chain/Dispatch 单测及真实报告 Worker 重启；唯一逻辑步骤、投递持久恢复、actor 不接管、临时编辑与基线替代 |
| F19–F20 | 真实 PostgreSQL 唯一写者/跨项目约束与 Publication/Confirmation CAS 单测；HTTP 保存、确认、回滚同键重放 |
| F21–F22 | Publication/AiPublication/Recovery 单测注入 DB/ref/缺对象/旧 attempt/中途改租约；真实 Git 对象与 PostgreSQL 约束验证 |
| F23–F25 | ManualEdits/ManagedSourceGit/CommitFiles/CommitDiff 单测；HTTP 固定 A/C diff 与历史源码读取 |
| F26–F27 | HTTP 旧报告可读、回滚前运行源码保留、项目 SSE 游标重放；事件事务回滚/广播失败/乱序版本单测 |
| F28–F30 | 普通甲乙/admin HTTP 11 项权限断言；Controller/Chain/Workflow/Initialization 单测补齐 actor 恢复、旧项目初始化与历史回退 |
| F31–F32 | 当前镜像全量 clean verify、六项门禁反例、全部默认服务完整构建与一次 up --wait；保留构建网络限制说明 |
| F33–F35 | 828 项 56.39 MB SQL 对比；真实 100.68 MB 报告的冷/热 readiness、input-preview、普通生成和继承单测 |
| F36–F38 | 828 项、单项 325776 字节、累计原始证据 31568076 字节；真实 Agent 分页读取与跨 Worker 检查点恢复，完成结果见下节 |
| F39–F41 | 真实 Worker 配额超限一次失败，结构化诊断、无残缺发布；Reader/Workspace/Runtime/Budget 单测覆盖路径/hash/ID/时间/输出边界及历史语义 |
| F42–F43 | 真实报告→迁移→执行器→校验→项目 B；ReportInput/Projector 单测证明沿用全部可投影项、双轨 ID、没有额外 KB 硬前置 |
| F44–F45 | HTTP soft/hard 回滚、AI_REVERT、幂等和旧源码可读；marker/部分失败/错误制品/后续提交冲突及恢复故障单测 |
| F46–F47 | HTTP 确认回滚候选后的 RESULT_PROVENANCE（candidateCount=0）；Projection/StatusWriter/Guard 单测验证状态继承、版本竞争、旧回写和补偿 |
| F48 | 同一大快照轻量迁移计数/冻结投影 SQL与字段等价，实际 HTTP 创建和固定输入复检；不提取 displayEvidence |
| F49–F50 | 真实动态容器挂载/资源/密钥隔离；强制中断后新 attempt 保留部分源码且仅发布一次，取消后无项目提交、租约释放和容器清理 |

发布故障矩阵的主要断言来自 `SourcePublicationServiceTests`、`SourceAiPublicationServiceTests`、`SourceBaselineMigrationTests`、`SourceAnalysisChainServiceTests`、`SourceTaskGateTests` 和 `SourceReportPublicationGuardTests`；每个测试都检查对象/数据库/状态或副作用，不以仅调用次数代替结果。所有对应测试属于上述 2593 项通过结果。

## 大数据性能与执行

- 独立 PostgreSQL 18.4 SQL 夹具：逻辑 JSON **56392518 字节**，存储 **56403411 字节**，未压缩。原逐项提取 SQL 实测 **46047.53 ms**；轻量继承 20 次 p95 **22.78 ms**，迁移资格计数 **1.21 ms**，迁移投影 **27.98 ms**。EXPLAIN 执行时间分别为继承 **3.871 ms**、计数 **0.736 ms**、投影 **2.241 ms**。字段等价、人工决定和迁移事实断言通过。
- 真实 HTTP 普通报告：828 项、当前类型化 manifest **100679022 字节**，生成 **18.694 秒**。API 重启后的首次 readiness **1693.742 ms**，随后 20 次 p95 **1048.506 ms**；返回 READY 与完整继承分母，不是门禁提前返回。input-preview 三次 **839.88/669.55/670.25 ms**，均 total=828/pageSize=20。
- 实际配额反例只临时调整隔离 Worker：工作区 2048 字节、输出预留 1024 字节；在 MATERIALIZE 阶段实际至少 8422 字节，返回 `REPORT_AI_REVIEW_INPUT_TOO_LARGE`、`WORKSPACE_BYTES`、`retryable=false`。数据库 retry_count=0，旧完整报告仍可读取。随后已恢复正常配置。
- 恢复测试额外放入旧计划摘要的合法非空检查点，验证新计划不混用；不是运行旧版引擎。Worker 重启后同一计划/配置摘要、原 actor 和输入摘要必须保持一致，已经完成批次的时间/hash 不变，预算保留失联 attempt 的预占部分。
- Worker cgroup 已观测内存峰值 **1666682880 字节**（后续样本另存资源报告），限额 4 GiB。单次报告临时工作区约 40 MB；强制停止进程无法执行 finally，重启同一容器保留上一 attempt 的私有临时目录，容器替换回收；正常完成/取消的工作区关闭逻辑由单测及实际运行验证。不把临时目录当作可复用检查点或长期源码仓库。

最终 AI 报告成功：**828/828 项、26/26 批次、828 条 TO_FIX、0 条待复核**。从创建到完成 **853.598 秒**，包含实际 Worker 强制重启和失联恢复等待；重试次数为 1。重启前两批的创建时间和结果哈希均未改变，原 actor、输入摘要、计划摘要、配置摘要一致；未混入人为注入的旧计划检查点。两个 attempt 共 27 条执行预占记录，累计计费预算 578 秒，保留失联批次未结算预占，未因重启重置预算。物化工作区计量 **34329560 字节**。证据为 `large-http-ai-complete.log`、`large-http-final.json`、`checkpoint-final-before.log`、`checkpoint-final-verified.log`。

完成后的实际 HTTP：报告详情 **285.81 ms**、readiness **846.18 ms**、input-preview **506.89 ms**、overview **872.79 ms**、迁移创建 **357.17 ms**；迁移创建成功冻结输入后立即取消，不发布候选。证据为 `large-final-check.json`。这些是单次实测；20 次预热分布和 p95 另列，不能混为同一种指标。

最终完整 Compose 镜像启动后的补验：真实迁移资格接口首次 **671.08 ms**、20 次热请求 p95 **389.62 ms**；报告 readiness 首次 **1408.69 ms**、20 次热请求 p95 **761.60 ms**，均经过有效报告/828 项输入判断，未被 STALE 或门禁短路。固定报告仍含 26 批/828 项，工作区 READY；当前 Worker 为 ONLINE、并发 2、活跃任务 0。证据为 `post-up-check.json`。

另在专用 PostgreSQL 短暂开启语句耗时日志，暂停本次 Worker，创建一条迁移任务后立即取消。HTTP 创建 **517.08 ms**；同一数据库连接从项目 advisory lock 执行完成（15:32:29.786 UTC）至 COMMIT 完成（15:32:30.228 UTC）约 **442 ms**，含事务内部处理及提交，毫秒日志精度。只创建这一条任务，没有调用模型或修改 head。随后恢复日志配置为原来的 -1 并启动 Worker。记录为 `lock-create-check.json`、`lock-create-pg.log`；原始 SQL 日志只保留在忽略目录。

实际失联实验发现并修复了两处恢复问题：REPORT_GENERATE 失联后原先直接失败，现在在有限次数内持久恢复为 PENDING，投递保持原 actor/输入并推进 attempt；批次配置摘要原先受跨 JVM Map 遍历顺序影响，现在排序序列化，已完成批次可真正跨进程复用。取消实验还补齐终态任务的修复租约回收，避免等待完整租约超时，并清理 Worker 线程的中断标记。对应边界单测包含在最终 2593 项中。

## 固定版本动态执行器

单独构建当前 `backend/executor/Dockerfile`，显式固定技能提交，不沿用默认 HEAD：

```powershell
docker --context default buildx build --builder rvport-source-baseline-builder --load --build-arg APT_URI=http://mirrors.ustc.edu.cn/ubuntu --build-arg SKILLS_REVISION=d0422e9614759b26ccf53594d025cebd520067c3 -t rvport-source-baseline-executor:validation -f backend/executor/Dockerfile .
```

构建成功，镜像 `sha256:6467ddce1d7628a8b3f172cb0dbeb2c2d2cd46a36f6e1473111f01cbaee5f8be`，Pi 0.73.0、Node 22.23.2。执行器 builder 为 4 GiB/2 CPU；实际任务容器经 inspect 核对为 **2 GiB/1 CPU/256 PIDs**，使用专用 internal 网络、drop ALL capabilities、no-new-privileges，input/baseline/prompt 只读，source/output 可写。项目 Git、其他运行、Docker socket 和后端密钥不可见。

固定版本镜像的真实重试实验：本地模型先写候选部分代码并等待，对核验归属的精确容器 ID 注入 kill；新 attempt 保留部分文件、重新核对固定输入并最终成功，retry_count=1，项目只发布一次。取消实验在工具执行中调用正式取消接口，任务 CANCELLED、head 不变、会话恢复 READY，租约和容器均清理。记录为 `executor-build-pinned-cached.log`、`executor-pinned-inspect.json`、`executor-pinned-retry-result.json`、`executor-pinned-cancel-result.json` 及同名前缀日志。模型为本地确定性协议夹具，验证真实 Agent/容器链路，不代表真实 AI 修复质量。

## 联调交付

可复用脱敏模板见 `src/test/fixtures/source-baseline/README.md`、`requests.json` 和相邻本地模型夹具；接口规范仍在本后端 OpenSpec 根。前端需要消费候选/基线分离、门禁和 SSE；源码管理不承担 diff 展示，独立 diff API 供 AI 修复代码框使用。
