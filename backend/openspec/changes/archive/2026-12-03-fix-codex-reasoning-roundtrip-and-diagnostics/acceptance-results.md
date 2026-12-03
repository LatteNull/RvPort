# 实施验证记录

初次验收日期：2026-12-02。本 change 的 36 项任务已完成。以下保留初次验收事实；2026-12-03 合并后的当前源码验证与后续授权部署见文末补充，不混用源码指纹或验收轮次。

## 边界与固定输入

- 分支 dev，起点 c7a1446；OpenSpec 根 backend/openspec。保留用户 README、项目汇报和图片变更。
- CLI lock SHA-256：8ce3285c011350aea515b2d5c233e4eea0f20aa283b0778e10833c05dd1810fc。
- OpenCodex lock SHA-256：ab708fdb93b46631d8cdbc3847951e891932624b3007ac2abee358f2ce90dde7。
- 既有第三方受控补丁脚本 SHA-256：3ca3e39f0dd0f066bbc50e99ee4667b75c560c6bb4f2cb8a9bef30052183a549。未增加第三方补丁或升级版本。
- 共享调用方包括个人模型兼容性测试、报告 AI 复核、日志比较和迁移运行时 Adapter；迁移容器执行器另有隔离边界。未恢复 KB_AI_EXTENSION。
- 原始失败任务没有 stderr 原因，仍不补写历史根因。本次确定性模型仅证明协议/执行行为，不代表真实模型判断质量。
- 独立 Compose 项目 rvport-codex-reasoning，网络 rvport-codex-reasoning-infra，卷均以该项目名为前缀；取消全部宿主端口映射，独立 workspace `/var/lib/rvport/codex-reasoning-acceptance`。API 2 GiB/2 CPU，Worker 4 GiB/2 CPU，数据库 1 GiB/1 CPU，其他服务 256–512 MiB/1 CPU。

## 已确认的实施细节

1. 固定 Codex 真实回传中 `content:null` 合法；summary 为数组，encrypted_content 为 ocxr1/txt。只开放 txt envelope；sig/red/upd/krc/nat、无 envelope 的纯文本形状未证明，保持拒绝。
2. 通用 OpenCodex provider 默认不重放 reasoning_content。配置 `preserveReasoningContentModels=[当前模型]`，并设置 `requiresReasoningPlaceholderModels=[]`，由第三方保留原推理文本且不补造占位文本。
3. 固定真实 Codex/OpenCodex 在沙箱内外均完成两轮工具调用、3 次模型请求；最后一次上游请求包含两条历史 reasoning_content，输出文件内容正确。控制文件为空，进程正常退出。无自有协议转换。
4. 控制通道只传私有 FD，监管进程关闭继承位，子进程采用白名单环境且不传 FD。第一条白名单拒绝固定，坏格式、未知版本、超限或截断记录不构成确定性失败证据。

## 最终单元测试与覆盖率

当前代码指纹 `fd55f52884d5c487f64656ef0f08f6e63e16fc2ca9e58482d2e1247cdfb8f8e4`，覆盖生产 Java/Python、Java/Python 测试及 pom。已与宿主当前源码只读挂载计算结果比对一致；测试后仅补充文档。

- 默认 Maven clean verify：2658 项，2642 通过、16 项按既有条件跳过，0 失败/错误；未启用数据库条件测试。JaCoCo 实际采集 1044 类，全部包门禁通过。
- Python：274 项通过；生产范围及加入模型夹具的扩展范围分别采集，两份结果均保留。
- JaCoCo exec/XML/HTML 与 Python JSON 的缺失、空文件、过期，以及整个 Surefire 报告目录缺失共 13 个负向门禁用例均失败；恢复原报告后门禁通过。未修改门槛或排除业务逻辑。

| 完整统计范围 | 行 covered/total（%） | 分支 covered/total（%） |
|---|---|---|
| Java 整体 | 29108/30159（96.5151） | 14133/15423（91.6359） |
| agentruntime | 286/288（99.3056） | 63/68（92.6471） |
| codexprovider | 700/723（96.8188） | 455/492（92.4797） |
| report.review | 1990/2108（94.4023） | 1732/1896（91.3502） |
| worker | 1209/1248（96.8750） | 447/478（93.5146） |
| Python 生产整体 | 1659/1689（98.2238） | 715/742（96.3612） |
| Python 加新增/复用模型夹具 | 1807/1839（98.2599） | 774/803（96.3885） |
| opencodex_guard.py | 284/288（98.6111） | 170/174（97.7011） |
| opencodex_runtime.py | 171/173（98.8439） | 78/80（97.5000） |
| agent_process_supervisor.py | 86/87（98.8506） | 27/28（96.4286） |
| report_ai_diagnostics_model.py | 105/106（99.0566） | 45/46（97.8261） |
| source_baseline_model.py | 43/44（97.7273） | 14/15（93.3333） |

范围包含未加载的自有源码。Java 仅沿用 jOOQ 自动生成代码排除；Python 不计第三方 node_modules。所有自有生产 Python 文件和上述两个模型夹具逐文件行/分支均至少 90%。第三方已批准补丁另有 Bun 20 项、67 个断言通过，不用第三方测试代替自有代码覆盖率。

实际命令（仓库根，所有编译和运行均在 Docker）：

```powershell
docker buildx build --builder rvport-local-builder --load --target unit-test --no-cache-filter unit-test -t rvport-codex-reasoning-unit:final --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -f backend/Dockerfile .
docker run -d --name rvport-codex-reasoning-unit-final --network rvport-codex-reasoning-unit-net --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' --entrypoint sleep rvport-codex-reasoning-unit:final infinity
docker exec rvport-codex-reasoning-unit-final python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-receipt.json
docker exec rvport-codex-reasoning-unit-final mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python:/workspace/backend/src/test/fixtures -e PYTHONDONTWRITEBYTECODE=1 rvport-codex-reasoning-unit-final python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q -p no:cacheprovider src/test/python
docker exec rvport-codex-reasoning-unit-final python3 -m coverage json -o /tmp/python-production.json
docker exec rvport-codex-reasoning-unit-final python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-receipt.json --python-json /tmp/python-production.json
```

扩展夹具命令见 `src/test/fixtures/README.md`。先前准备期间遇到 Maven 缓存下载、将 target 目录直接挂载导致 clean 不能删除、PowerShell 未引用 Maven 属性导致参数拆分等验收命令问题，均已修正并由上述最终完整默认运行覆盖。定向测试不是最终验收的替代品。

## 真实 CLI、接口与报告证据

- 锁定真实 CLI：Codex 原生 Responses、Codex CHAT、DSH、OpenCode 各通过三项 probe；并发动态 profile、临时超时后的恢复及历史测试不回写、跨用户 404、真实 apply_patch 均通过。
- 真实 OpenCodex 协议验收覆盖 UTF-8 逐字节输出、并行工具、缺少终态、缺 usage、未知 finish_reason、非法内容、错误工具参数、重定向和身份准入；另有 24 个真实 envelope 往返组合覆盖空/非空 txt、三种 status、content 缺省/null/空数组/文本数组，核对上游收到的 reasoning_content。
- 沙箱内外真实两轮工具检查环境中无状态 FD/路径/受管标识，进程打开的 FD 中无控制文件。取消、超时、断流、401/403/429/500 等 12 个真实 CLI 异常场景均按预期结束并清理。
- 公开任务/报告/日志增量/日志内容/日志下载/项目 SSE/报告下载共 145 份响应、90 个事件检查通过；假密钥、含凭据 URL、推理文本和控制 FD 标识均未出现。独立无权用户读取任务、报告、日志、SSE 和下载均为 404。人工排除、恢复、幂等重放和确认清单通过。

| 场景 | 任务 / 结果 | 检查点和执行证据 |
|---|---|---|
| 固定原源码副本 22 项，Codex 可控上游 | cb258ca0-e0ff-4508-adf4-b7bbe786c1d6 / SUCCEEDED | 1 批、3 次模型请求；22 个唯一输入、双语依据与源码引用均验证 |
| 72 项三批完整成功 | a365e54d-b95c-4370-953f-7fb6a295f42e / SUCCEEDED | 3 批、9 次模型请求；72 个唯一完整结果 |
| 72 项中途故障恢复 | 901798f3-8341-4b9f-a061-480002a5dd49 / SUCCEEDED | 3 个真实 attempt、3 检查点、累计 28 秒；模型完成次数仅 3，已完成批次未重复执行 |
| 72 项第二批 guard 拒绝 | a627fed8-435c-47a9-b56d-c3d2111e313c / FAILED | BODY_LIMIT、1 attempt、1 检查点/32 项、累计 14 秒；不可重试、未发布报告 |
| 72 项持续服务失败 | 2d9f9ea7-3acf-4faa-8d17-c8ac014fcac9 / FAILED | UNKNOWN 保持证据边界；3 attempts、1 检查点、累计 19 秒；未发布报告 |
| DSH 800 项完整成功 | e8d9db0c-3a12-4fb3-8517-71c38a92c9ac / SUCCEEDED | 25 批、75 请求；800 个唯一结果、双语依据和源码引用均验证 |
| DSH 800 项中途恢复 | 3db02230-ced3-4422-bf8c-1f017b612462 / SUCCEEDED | 2 attempts、25 检查点；82 请求含 7 次模型故障响应，成功批次仅 25；累计活跃 274 秒、任务墙钟 809 秒 |
| 已授权真实 GLM-5.3-FlashX + Codex，固定原源码 22 项 | f0e93322-acee-473a-8b44-f63c36628b1b / SUCCEEDED | 1 attempt、1 检查点；22 个唯一有效结论，22 待修复、0 待复核；累计活跃 331 秒、任务墙钟 346 秒 |
| 72 项累计活跃预算耗尽 | 334625a1-35a6-4571-a1fb-c08126407d28 / FAILED | 独立测试 Worker 临时设 1 秒预算，真实超时、remainingBudgetSeconds=0；1 attempt、0 检查点、0 上游请求，未重试、未发布 |
| STANDARD 回归 | 0c1e6311-7ecc-4268-b571-0d7f56ba1f24 / SUCCEEDED | 同一 22 项输入生成普通报告；旧增强报告仍可下载 |

向独立 RabbitMQ 重复投递已失败 guard 任务和已成功恢复任务后，状态及 attempt 数保持 1/3，没有复活任务或重跑批次。该重复投递不影响用户队列。

真实模型报告 ID 为 `767ea603-6323-4393-bc3f-433e1a7b7da3`，已导出为私有证据 `real22-report.json`。真实模型判断是这次运行的输出，不宣称其正确性已经人工确认。三类失败任务的 MIGRATION_REPORT 制品数均为 0，真实模型成功与 800 项恢复成功各有 2 个完整制品。首次 DSH 800 项任务墙钟 911 秒、累计活跃 295 秒；墙钟包含输入准备与持久化，不能与 Agent 活跃预算混用。

预算耗尽沿用 `REPORT_AI_TIMEOUT` 和真实 TIMEOUT 事实；故障类别本身可重试，但剩余累计预算为零，Worker 不再次投递。跨 attempt 累计计费另由 72 项恢复/持续故障和 DSH 800 项恢复用例证明。未通过提高生产默认配额或忽略超时完成验收。

## Compose、资源回收与交付核对

独立候选后端镜像 SHA-256 `5452c6beb451376b9ed55cad804ab58ef06d21c39c992946d09d3ffb1aed8e5d`。从仓库根顺序完成全部默认服务的 Compose 构建，随后一次 `docker compose up -d --wait` 成功；默认服务健康，Worker 心跳 ONLINE、报告沙箱 AVAILABLE。后端候选 JAR 中 guard 与当前源文件摘要一致。没有新增部署服务，模型容器仅是验收夹具。

```powershell
docker compose --env-file .migration-reports/codex-reasoning-fix/compose.env -f docker-compose.yml -f .migration-reports/codex-reasoning-fix/compose.override.yml --parallel 1 build
docker compose --env-file .migration-reports/codex-reasoning-fix/compose.env -f docker-compose.yml -f .migration-reports/codex-reasoning-fix/compose.override.yml up -d --wait
```

累计预算用例先停止独立项目的普通 Worker，再以额外的私有 override 启动同一候选镜像：`JAVA_TOOL_OPTIONS` 加 `-Drvport.report-ai-review.max-active-seconds=1`，Worker ID 为 codex-reasoning-budget-worker。未改生产代码或用户配置。使用正常报告 API 提交后核对真实超时、数据库累计 1 秒、剩余 0、一个 attempt 与零发布制品。

日志检查仅有对应故障注入的安全失败记录及测试账号邮件功能未启用提示；测试秘密/URL/推理正文未进入 API 或 Worker 日志。最后检查正常 Worker、预算 Worker 及 CLI 容器均无 Codex、OpenCodex、DSH、OpenCode 或工具后代残留。

已导出报告并删除 rvport-codex-reasoning 项目的全部容器、两个专用网络、Compose 数据卷及 unit-target 卷；独立宿主 workspace 为空。仅保留专用候选镜像/构建缓存和私有验收证据，未修改用户镜像标签。用户 rvport 项目原 7 个容器 ID 与开始前完全一致，均持续运行；dev 分支、前端、工具源码、远程环境不变，用户原有 README/汇报文件保持原状。未执行 sync、archive、commit、push 或替换用户测试容器。

证据位于仓库根忽略目录 `.migration-reports/codex-reasoning-fix/`：`final-unit.log`、`surefire-reports/`、`jacoco/`、`jacoco.exec`、`coverage-receipt.json`、`final-coverage-gate.json`、两份 Python JSON、`gate-negatives.json`、`protocol/`、`cli/`、`envelope-matrix.json`、各业务场景 JSON 和 Compose 日志。不提交真实凭据、用户源码、推理正文或原始模型日志。

## 任务与需求映射

| 任务组 | 对应证据 |
|---|---|
| 1.1–1.5 固定事实/范围 | 分支、锁摘要、用户容器前后 ID、独立资源声明、原输入副本与真实扫描、覆盖率源指纹 |
| 2.1–2.6 准入和转发 | test_reasoning_roundtrip、guard HTTP 单测、真实 24 组合 envelope、真实两轮工具、既有协议负向用例 |
| 3.1–3.6 控制通道和分类 | supervisor/runtime 单测、ControlledAgentStatusTests、AgentExecutionFailureTests、FD 工具检查、真实异常/取消回收、公开出口敏感标记检查 |
| 4.1–4.5 报告契约 | 报告首/中批失败单测、72 项成功/恢复/拒绝、重复投递、公开接口与权限、人工处置/确认、普通报告、contracts.md |
| 5.1–5.7 完整 CLI/模型 | 旧版拒绝复现、新版沙箱内外两轮、24 组合矩阵、真实 CLI/动态 profile/probe、22/72/800 项报告、真实 profile、预算与资源回收 |
| 6.1–6.7 质量和交付 | 当前 unit-test clean verify、两份 Python 分支报告、完整模块门禁、13 个缺失/陈旧报告负例、完整 Compose、范围核对与 OpenSpec strict validate |

OpenSpec 在 backend 根执行 `openspec validate fix-codex-reasoning-roundtrip-and-diagnostics --strict`。实现验证完成后的下一阶段为按用户指令同步规范及归档；本轮不自动进入下一阶段。

## 2026-12-03 合并回归与归档核对

在 dev 合并 upstream/dev（基础提交 958cfd2）并恢复 stash 后，完整工作区重新执行独立 Docker 单元测试和覆盖率。当前受测源码指纹为 `7042c52be9c4cb2e7a881550ecaad0b7b608ad2c41eb849455032e3a570283cb`。此次合并只为源码工作流 overview 协调人工条目迁移资格，未扩大 reasoning envelope 支持范围、第三方补丁或协议转换边界。

默认 Java 2,678 项、0 失败、0 错误、17 项数据库条件测试跳过；Python 274 项通过。JaCoCo 实际采集、完整来源指纹与统计门禁通过。真实数据库补充验证单独执行，不计入默认覆盖率。当前结果如下：

| 范围 | 行 covered/total（%） | 分支 covered/total（%） |
|---|---|---|
| Java 整体 | 29220/30282（96.4930） | 14204/15496（91.6624） |
| agentruntime | 286/288（99.3056） | 63/68（92.6471） |
| codexprovider | 700/723（96.8188） | 455/492（92.4797） |
| report.review | 2003/2121（94.4366） | 1738/1902（91.3775） |
| worker | 1209/1248（96.8750） | 447/478（93.5146） |
| Python 自有生产整体 | 1659/1689（98.2238） | 715/742（96.3612） |

其他同工作区受影响包 project、source.baseline、ai.migration 同样达到行/分支 90%。范围继续包括未加载自有代码，仅按既有规则排除 jOOQ 自动生成代码和第三方 node_modules。本轮不把 12 月 2 日真实模型、CLI 和 800 项完整验收冒充为重新执行；保留上文原始记录，合并后重新验证全部默认单测及受合并影响的接口路径。

关键命令（工作目录为仓库根）：

```powershell
docker buildx build --builder rvport-local-builder --target unit-test --load -t rvport-stash-verify-unit:local --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -f backend/Dockerfile .
docker exec rvport-stash-verify-unit mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec rvport-stash-verify-unit python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-stash-verify-unit python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/receipt.json --python-json /tmp/python.json
docker exec rvport-stash-verify-cli docker compose --parallel 1 --env-file .migration-reports/stash-restore-20261203/compose.env -f docker-compose.yml -f .migration-reports/stash-restore-20261203/compose.override.yml build --builder rvport-local-builder
docker compose --parallel 1 --env-file .migration-reports/stash-restore-20261203/compose.env -f docker-compose.yml -f .migration-reports/stash-restore-20261203/compose.override.yml up -d --wait --no-build --pull never --wait-timeout 180
```

独立 rvport-stash-verify 全量 Compose 构建、默认 7 服务启动、健康检查与 Worker 实际消费通过；源码、KB、普通报告、人工条目、迁移 readiness/overview、基线门禁及 SSE 回归通过。测试设施的 MinIO 密钥不一致曾导致失败，已修正隔离配置并重跑；不修改产品代码掩盖此错误。所有实际命令、失败/成功日志、覆盖率 JSON/HTML 和接口断言见仓库根忽略目录 `.migration-reports/stash-restore-20261203/`，本轮独立资源已清理。

之后用户另行要求更新本地容器，才将已验证镜像 `38ee4adca12d44b9ccb4303bf1860c18b51f9333fb18cbd80dc4658db71e2221` 替换本地 API/Worker。部署前指纹匹配、无活动任务，数据/配置/前端保持不变；API 健康、Worker ONLINE。该部署证据独立保存在 `.migration-reports/local-update-20261203/`，不作为隔离功能验收，不再将此前“未替换用户容器”描述当作当前状态。

本次按用户明确授权同步三份 delta 并归档本 change。归档前核对 36/36 任务、契约与证据，执行 change 和主规范严格校验；只更新规划文档及主规范，不修改业务代码、前端、工具、远程或运行环境。不 commit/push，不删除 stash。
