# CMake 探测筛选补充验收（2026-12-10）

## 范围与证据

用户在验证构建 `22d99097-3d36-408e-885f-25892e8097b3` 后明确授权筛掉非项目的 CMake CompilerId/CompilerABI。该历史构建保留原记录与制品，不做重写。本补充沿用 `fix-bitcode-clang-header-resolution`，在 backend 内追加 6 项任务；`dev` 不变，不更新用户测试容器，不修改前端或工具源码。

`produce_bitcode.py` 通过本项目 CMakeCache、标准路径、语言与探测文件名组合识别，在计划和 TU 预算之前排除。支持已删除的 TryCompile 目录。未知、同名项目文件、符号链接和未经证实的外部路径继续走原校验。排除不作为失败或 skipped，不影响真实失败；全探测时仍是零项目计划，不伪造 READY。

`BitcodeArtifactService` 从生产器 stdout 读取结构化排除事件，白名单校验后写入授权 TOOL 日志（最多 1000 行、单行最多 1024 字符），重建双语说明，超量明确记录截断；不保存来自远端的任意文本、路径、命令或凭据。原始编译数据库及 SHA 保持可追溯，manifest 仍使用 2.1，不改变历史幂等复用。

## 最终单元与覆盖率

最终镜像为 `rvport-cmake-probe-unit-audit:1210`。容器 `rvport-cmake-probe-audit-unit-1210` 在专用网络运行，限制 2 CPU/6 GiB 和 `MAVEN_OPTS=-Xmx1536m`。Python **332 项通过**；完整 Maven `clean verify` **2818 项、18 项既有环境依赖跳过、0 失败/错误**。新加测试无跳过。

| 范围 | 行 | 分支 |
|---|---:|---:|
| Java 整体 | 29673/30711（96.6201%） | 14515/15796（91.8904%） |
| Java buildvalidation.bitcode | 810/841（96.3139%） | 458/504（90.8730%） |
| 后端 Python 整体 | 1909/1946（98.0987%） | 852/886（96.1625%） |
| Python bitcode producer | 593/602（98.5050%） | 264/275（96.0000%） |

使用现有 coverage gate start/verify，核对当前源码/测试指纹和 JaCoCo 实际数据、XML、Python JSON。包含未加载自有源码；仅沿用 jOOQ 自动生成和 agent-cli/node_modules 第三方排除，无门槛或范围缩减。最终报告在 `backend/.migration-reports/cmake-probe-1210/audit-final/`；前两轮报告属于中间候选，不能替代此目录。

从仓库根实际构建命令：

```powershell
docker buildx build --builder rvport-local-builder --load --target unit-test -t rvport-cmake-probe-unit-audit:1210 -f backend/.migration-reports/cmake-probe-1210/Dockerfile .
docker run --name rvport-cmake-probe-audit-unit-1210 --network rvport-cmake-probe-build-1210 --memory=6g --cpus=2 -e MAVEN_OPTS=-Xmx1536m -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-cmake-probe-unit-audit:1210 sh -ec 'python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-start.json; python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python; python3 -m coverage json -o /tmp/python.json; mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify; python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-start.json --python-json /tmp/python.json > /tmp/coverage-gate.json'
```

私有 Dockerfile 是 backend/Dockerfile 的逐字节副本，仅 Dockerfile 专用 ignore 补充排除历史 `.migration-reports` 和嵌套 `.git`，不改公开构建配置。

## 真实编译回归

独立 fixture 容器中实际执行：

```powershell
docker exec -w /workspace/backend rvport-cmake-probe-fixture-prep-1210 python3 -m pytest -q src/test/fixtures/bitcode-headers/test_real_headers.py
```

**20 项通过（17.24 秒）**，使用真实 GCC 12.4/13.3、CMake 3.28.3、Bear 3.1.3 与锁定 Clang 21.1.8 bundle。新增真实 C/C++ 项目通过 Bear 采集配置与编译，确认 ID/ABI 探测均存在且被排除，最终两条业务 TU 全部生成 READY、llvm-dis 可读。旧 AVX2、标准库、参数控制、真实失败保留回归继续通过。没有在真实 SSH 机器执行新测试，也不把该夹具等同 openEuler 的完整环境复验。

fixture 构建尝试使用 default builder 被 Docker context 拒绝，未修改全局 context；随后在专用资源内按 fixture Dockerfile 的安装清单运行 apt 并 commit 专用 fixture 镜像。包安装、测试和所有代码执行均在 Docker。

## 独立 Compose

从根目录串行完整构建全部默认服务，使用专用 project、网络、卷及 29980/29981 端口；API/Worker 均只挂专用 workspace volume，无用户 workspace bind 或 docker.sock。SSH 目标为同一专用网络的 header-target，不发布 SSH 端口，不连接真实模型或远程服务器。

```powershell
$env:COMPOSE_PARALLEL_LIMIT='1'
docker compose --env-file backend/.migration-reports/cmake-probe-1210/compose.env -f docker-compose.yml -f backend/.migration-reports/cmake-probe-1210/compose.override.yml -p rvport-cmake-probe-1210 build --builder rvport-local-builder
docker compose --env-file backend/.migration-reports/cmake-probe-1210/compose.env -f docker-compose.yml -f backend/.migration-reports/cmake-probe-1210/compose.override.yml -p rvport-cmake-probe-1210 up -d --wait --wait-timeout 180
docker exec -w /checks rvport-cmake-probe-fixture-prep-1210 python3 acceptance.py
```

初次夹具没有未带版本号的 cc/c++，正常报告主构建失败；在独立目标建立到已安装 GCC13 的标准命令链接后重新验证通过。这不是 bitcode 产品修复。初次成功业务验收发现生产器 stdout 未被持久化，已补齐 Java 白名单日志处理及单元；最终候选重跑全量单元与 Compose，不能用前次无诊断版本代替。

最终完整构建和默认服务 `up -d --wait` 均退出 0；API、前端、数据库、缓存、消息队列、对象存储和 SSH 目标 healthy，Worker 正常运行，执行器自检退出 0。日志仅有首次空库 Liquibase 创建前探测锁表不存在的记录，随后迁移及服务启动成功，无未处理业务异常。

- 首次配置构建 `ce5065cb-11c7-45a8-b8ba-185e7b94e4de`：3 个业务 TU、3 produced、0 failed，READY；数据库持久化 4 条排除日志，分别为 C/C++ CompilerId 与 CompilerABI，原输入索引 0–3，均含双语说明且无私有路径。
- 清理重建 `e50a5dd3-e23f-47e0-875b-cd0af9cdad3d`：同样 3/3、READY。
- 两次通过正常 API 创建归档并下载，核对 manifest、bundle、每条 BC SHA 和 llvm-dis 可读（6 个 BC 均通过）；重复下载字节不变。更新验收镜像前的两个成功构建，其摘要与归档 SHA 也保持不变。
- 最终 unit 镜像：`sha256:e276ed9182d3b3c381b2c1f76c3174b52c7ff1f95faa9047d82e06461cd887ea`；最终 backend：`sha256:63f3c6ee0f96beb9a6f6992251bb3412e6bb5b9b930bfa63330f31042cea8c12`。确认运行 JAR 内包含最终 producer 和排除日志处理类。

证据根为 `backend/.migration-reports/cmake-probe-1210/`：`unit-audit.log`、`audit-final/coverage-gate.json`、`audit-final/jacoco/index.html`、`audit-final/surefire/`、`real-headers.log`、`compose-audit-build.log`、`compose-audit-up.log`、`compose-audit-business.log`、`compose-results.json`、`exclusion-audit.log`、`compose-health.json`、`compose-logs.log` 及两份下载归档。初始候选、失败夹具和中间验证日志保留，以区分复验过程。

## 清理与交付

已移除本轮四个测试/准备容器；对专用 Compose 执行 `down --volumes`；删除 build 网络、本轮镜像标签及从本轮构建日志明确识别的无引用中间镜像。未执行全局 prune。

`cleanup-inventory.json` 中容器、数据卷、网络和镜像四项均为空。`user-before.txt` 与 `user-after.txt` 证明既有本地 API、Worker、前端和基础服务的容器 ID/启动时间未变。本补充未更新用户测试环境，未提交、推送、同步主规范或归档；用户历史构建仍保留原有 PARTIAL 状态。
