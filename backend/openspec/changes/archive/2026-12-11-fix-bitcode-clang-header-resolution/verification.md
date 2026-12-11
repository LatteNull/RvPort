> 本文记录最初的 Clang 头修复验收。2026-12-10 用户追加的 CMake 探测筛选及最终候选验证见 [补充验收记录](verification-cmake-probes.md)。

# 实施与验收记录

日期：2026-12-10。工作目录：backend；分支：dev；起始 HEAD：`282e38f100fa9ca2c6152caebcbc94e18c4ff089`。

## 范围与资源

本轮修改后端 bitcode producer、`buildvalidation.bitcode` 资源校验/摘要及对应测试、文档。不修改 CMake 分类、前端、工具源码或历史制品。既有 `.gitignore`、`docs/演示脚本.md`、`docs/演示项目准备方案.md` 保持用户原有内容。

独立资源前缀为 `rvport-bitcode-header-`，日期后缀 `1210`；Compose project 为 `rvport-bitcode-header-1210`，验收入口端口 29980/29981。原 `rvport` 项目及其卷、网络、镜像标签不变。原始日志与运行数据仅保存于 `.migration-reports/bitcode-header-1210/`。

## 编译与单元结果

- 最小业务源码固定在 `src/test/fixtures/bitcode-headers/`，包含 AVX2 和 C/C++ 标准库。
- 独立容器中的 GCC 为 Ubuntu GCC 12.4.0、13.3.0；使用后端镜像内锁定的 LLVM 21.1.8 bundle，在新的临时根解包后执行。未获得原 openEuler 12.3.1 对应环境，不将通用 GCC12 回归表述为该发行版复验。
- 最终真实回归 **18 项通过**：旧 GCC 私有头注入失败、新头解析生成有效 BC、原 GCC 标准库版本断言、显式冲突与项目包装头、禁用搜索、resource-dir、sysroot/response-file、bundle 搬迁身份不变及资源损坏拒绝，以及业务 TU 成功但 CMake 越界记录仍失败。
- 默认独立单元容器完整 `clean verify`：**BUILD SUCCESS**，2816 项、0 failure/error，18 项按原有环境条件跳过；没有跳过本轮新测试。完整后端 Python：**304 passed**。
- 带采集凭据的完整 Java/Python 门禁通过；最终 unit-test 镜像内源码/测试指纹与门禁凭据一致。单独移走 JaCoCo exec、XML、Python JSON、采集凭据时均非零退出，恢复后重新校验成功。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| Java 整体（默认独立运行） | 29647/30685 = 96.6172% | 14493/15772 = 91.8907% |
| Java `buildvalidation.bitcode` | 784/815 = 96.1963% | 435/480 = 90.6250% |
| 后端自有 Python 整体 | 1856/1893 = 98.0454% | 821/854 = 96.1358% |
| Python `produce_bitcode.py` | 540/549 = 98.3607% | 233/243 = 95.8848% |

采集凭据那轮 Java 整体分支为 14492/15772 = 91.8844%；两轮均达标，受影响包计数相同。沿用既有 jOOQ 自动生成排除；Python 统计 analysis、bitcode、agentruntime、agent-cli 全部自有源码，包括未加载文件，排除第三方 node_modules。未缩小范围或降低门槛。

## 矩阵映射

| 契约 | 验证入口 |
|---|---|
| H01–H03 | `test_real_headers.py::test_real_gcc_avx2_old_failure_and_fixed_standard_libraries` |
| H04 | `test_explicit_private_conflict_and_project_wrapper` 与 `test_trace_checks_actual_selection_and_preserves_wrapper` |
| H05–H07 | `test_disabled_search_positive_negative`、`test_resource_selection_and_missing_standard_library`、`test_two_sysroots_response_and_equivalent_relocation` |
| H08 | `RemoteBitcodeToolchainManagerTests`、`test_resource_boundary_and_missing_headers`、真实 bundle fixture |
| H09 | `test_bounded_process_capture_exit_and_overflow`、`test_resource_probe_rejects_invalid_output`、`test_search_failure_not_cached` |
| H10 | `test_plan_removes_only_implicit_private_and_keeps_identity`、资源内容身份单元、`test_relocated_resource_identity_and_corruption`；Compose 首次/恢复运行规范化身份相同 |
| H11 | `test_diagnostics_redact_keep_first_error_and_bilingual`、`test_normalization_failure_keeps_tu_context_and_secret` |
| H12 | `test_pipeline_mixed_outside_cmake_preserves_partial`、原 pipeline 分母/故障隔离单元 |
| H13 | `BitcodeArtifactServiceTests` 及独立 Compose 读写/下载验收 |
| H14 | `test_search_cache_context_and_environment`、计划缓存调用次数单元 |

## Compose 与实际业务链路

从仓库根构建全部默认服务；最终一次 `up -d --wait` 退出 0。前端、API、Worker、PostgreSQL、Redis、RabbitMQ、MinIO 和专用 SSH 夹具健康；ai-executor 自检退出 0。启动日志中 PostgreSQL 首次查询尚未建立的 Liquibase lock 表有一条初始化错误，随后迁移完成、服务健康；业务链路无未处理异常。

专用项目通过正常登录/首次改密、源码上传、环境绑定和构建 API 创建，不修改业务数据库：

| 场景 | 主构建 | BC | 验证 |
|---|---|---|---|
| 正常 AVX2 + C 标准库 | SUCCEEDED | READY，2 成功/0 失败 | 实际 SSH GCC 构建、受管 Clang 生成、上传及归档下载 |
| 显式 GCC 私有 include | SUCCEEDED | PARTIAL，1 成功/1 失败 | `HEADER_SEARCH_CONFLICT` 双语说明，不泄露私有绝对路径，另一个 TU 继续生成 |
| 标记有效但删除 immintrin.h | SUCCEEDED | READY，2 成功/0 失败 | 自动拒绝缓存、重新部署并恢复，不修改系统编译器 |

三次下载中，嵌套 bundle manifest 与单独 manifest 字节相同；逐 BC SHA-256 匹配，`llvm-dis-21` 可读取。正常与缓存恢复两次规范化编译身份相同，显式冲突输入身份不同。后续构建后重新读取之前构建及三份归档，摘要不变、下载 SHA-256 不变。同 run 制品复用、旧可选标记缺失由 `BitcodeArtifactServiceTests` 覆盖。未重跑或改写用户已有项目及制品。

## 实际命令与报告

以下 PowerShell 命令的工作目录为仓库根，除显式容器内路径外。本地 Kiri 的独立 BuildKit 无法直接解析本地 runtime 标签，真实编译夹具由专用容器安装 GCC12/13、pytest/coverage 等依赖后提交为本轮镜像；未改动用户镜像或容器。

完整复建中发现旧本地验收资料被带入构建上下文，已中止该轮；最终使用私有目录中的 Dockerfile 字节相同副本及专用 ignore，额外排除 `**/.migration-reports`、`**/.git`，未修改根配置或项目源文件。两个 Dockerfile SHA-256 均为 `b0f1780f5c3ff9c9b637d733460a735349a68bf66c3007b6c03d45cc429a3f21`。

```powershell
$env:COMPOSE_PARALLEL_LIMIT='1'
docker compose --env-file backend/.migration-reports/bitcode-header-1210/compose.env -f docker-compose.yml -f backend/.migration-reports/bitcode-header-1210/compose.override.yml -p rvport-bitcode-header-1210 build --builder rvport-local-builder
docker buildx build --builder rvport-local-builder --load --target unit-test --progress plain -t rvport-bitcode-header-unit:1210 -f backend/.migration-reports/bitcode-header-1210/Dockerfile .
docker run --name rvport-bitcode-header-default-1210 --network rvport-bitcode-header-build-1210 --memory=6g --cpus=2 -e MAVEN_OPTS=-Xmx1536m rvport-bitcode-header-unit:1210
docker compose --env-file backend/.migration-reports/bitcode-header-1210/compose.env -f docker-compose.yml -f backend/.migration-reports/bitcode-header-1210/compose.override.yml -p rvport-bitcode-header-1210 up -d --wait
docker exec rvport-bitcode-header-check-1210 python3 /checks/acceptance.py success
docker exec rvport-bitcode-header-check-1210 python3 /checks/acceptance.py conflict
# 仅专用 header-target 内移走受管 immintrin.h，保留有效缓存标记后：
docker exec rvport-bitcode-header-check-1210 python3 /checks/acceptance.py recovery
docker exec rvport-bitcode-header-check-1210 python3 /checks/acceptance.py history
docker exec rvport-bitcode-header-check-1210 python3 /checks/check_downloads.py
```

另在独立单元容器 `/workspace/backend`，以 `PYTHONPATH=/workspace/tools/memory-order-analyzer/python` 执行完整采集（先 start，测试期间不更改源文件）：

```sh
python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-start.json
mvn -B -s /opt/maven-cache/settings.xml -Dmaven.repo.local=/opt/maven-cache/repository clean verify
python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
python3 -m coverage json -o /tmp/python.json
python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-start.json --python-json /tmp/python.json
python3 /tmp/check_missing_reports.py
```

主要证据均位于私有 `.migration-reports/bitcode-header-1210/`：

- `default-unit.log`、`default-surefire/`、`default-jacoco/`：最终镜像默认入口的独立结果。
- `final-unit.log`、`coverage-gate.json`、`coverage-start.json`、`coverage-negative.json`、`python-coverage.json`、`jacoco/`、`jacoco.exec`：完整质量门禁及来源。
- `real-headers.log`：最终 18 项真实编译回归。
- `compose-final-build.log`、`compose-up.log`、`compose-health.json`、`compose-logs.log`、`compose-business.log`、`download-checks.json`、`header-{success,conflict,recovery}.zip`：运行证据。
- `images.txt`、`image-source-fingerprint.txt`：候选镜像及源/测试指纹。最终 unit 镜像 `sha256:90be08b9e0432bb025be9889b6418b29ae82de2a88b3cf1b3179f1c5465fbc40`，后端 `sha256:325a9ae0f4973d7883c0990494b5eb744cb1aebc5af101fd1bccd33d6e430eb8`。

## 清理与交付边界

已移除本轮检查、默认单元、完整门禁、依赖安装容器，执行专用 Compose `down --volumes`，删除专用构建网络及六个本轮镜像标签；额外检查本轮构建日志中的无标签镜像。未执行全局 prune，未清理用户 BuildKit 缓存。清理命令结果保留在 `cleanup.log`；验收前缀下容器、卷、网络、镜像均为空。

用户原有 `rvport` 服务仍运行，检查记录在 `user-environment-preserved.txt`。未修改前端、工具源码、远程环境或当前用户测试环境；没有 commit/push，没有同步主规范或归档。CMake 探测筛选和原 openEuler 精确环境复验仍不在本次已通过声明中。
