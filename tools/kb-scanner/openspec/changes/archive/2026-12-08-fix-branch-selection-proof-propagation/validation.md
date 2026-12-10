# 实施与验收记录

记录日期：2026-12-03，更新于 2026-12-04。状态：此前真实工程组合修复及重新验收完成；新增自动候选准入需求仅规划完成，尚未实现/验收，不具备归档条件。最终结论以“2026-12-04 新候选完整测试”及其后的规模、Compose 和清理记录为准；旧候选记录仅供追溯。

## 范围与版本

- 开发分支：`dev`。
- 起始提交：`062b7e663657880987b6ec36f1e3eee1dc90b718`；起始 tree：`b27b4f3dc2079d4c7039a62d172729b12ff4402e`。
- 改动限于 `tools/kb-scanner`；未修改后端、前端、其他工具及知识资产。
- 上一轮已验证 tree 为 `2118b11466277effb0b83716bdb543c85c7581e8`；后续只更新验收记录和任务勾选。下述早期开发记录不能替代末尾最终验收。

## 已获得的开发验证证据

工具依赖镜像构建命令（仓库根）：

```powershell
docker build --target kb-scanner-test -t rvport-kb-branch-proof-base:local -f tools/kb-scanner/Dockerfile.test .
```

镜像 ID：`sha256:b8fd2a7a7e895de40185c501f5e06233393ddcbe4161243e046a52566dc72973`。开发验证使用该镜像依赖及只读挂载的工具源码；它不是最终不可变源码镜像。

| 验证 | 实际结果 | 限制与证据位置 |
|---|---|---|
| 当前 HEAD 的三个自包含旧行为复现 | 直接架构宏 inactive，本地常量宏 partial，CMake 显式宏 partial | 专用报告卷 `/tmp/branch-baseline-cases.json` |
| 整体隔离单元门禁 | 1069 项通过；216 个源码文件；整体行 97.6543%、分支 94.9245%；门禁 `passed=true` | 工具目录 `.migration-reports/branch-proof-1203/overall2.log`；此后有局部修正和新增测试，必须重新运行 |
| CLI 组件回归 | 一轮 5 项通过，包含默认 V2、显式 V1 和多 target | 后续单配置身份修正及新增特性宏断言尚待重新验证 |
| 800 引用开发试跑 | 800 条均 inactive；8.5968 秒，峰值 521156 KiB | 专用报告卷 `/tmp/first-scale.json`；仅一次且并行执行其他工作，不是正式三次中位数验收 |
| 完整回归 | 326 项执行，4 项失败 | `.migration-reports/branch-proof-1203/regression-only.log`；不得标记通过 |

完整回归的失败包括测试模块清单遗漏及输出基线差异。清单已补充；输出差异仍在逐项审校，不直接替换 golden。审校发现单配置使用点身份曾被误投影为 `configuration_conflict`，已修正配置命名逻辑，尚待恢复容器执行后复验。源码证据链增加定义到条件的关系应独立审查，不能以总发现数不变替代差异核对。

## 环境阻塞与未完成工作

独立资源前缀为 `rvport-kb-branch-proof`；Compose project 为 `rvport-kb-branch-proof-1203`。配置和日志保存在工具目录 `.migration-reports/branch-proof-1203/`，临时凭据不纳入源码。

独立 Compose 构建期间，Kiri 的新容器执行、`docker top` 及 WSL 只读查询挂起。已有容器列表仍可读取，尚未确认具体根因。未执行 Compose `up`，未重启 Kiri，未更改当前用户部署。恢复 Kiri 可能影响用户测试容器，已请求额外授权；得到回复前不执行恢复。

剩余验收包括：

- 复验最后的配置身份、跨 include 预算和新单元/组件断言；完成输出差异审校。
- 登记最终候选身份，重新构建并执行默认完整工具门禁，确认整体和受影响模块行/分支均至少 90%。
- 完成至少 800 引用及嵌套、多配置的旧版/候选三次性能比较，检查预算、峰值内存与未截断条目数。
- 完整独立 Compose 构建、一次 `up -d --wait`、健康/日志及源码导入—扫描—报告业务验证。
- 导出报告，完成规格场景映射、逐项验收账本和 OpenSpec 校验。

静态分支排除不代表 RISC-V 实际构建或测试通过；系统头、未知特性宏和不完整适用配置仍必须保留证据缺口。

## 2026-12-04 恢复后的首轮候选验收

用户已恢复 Kiri；恢复后 Docker API、独立容器执行正常。上述 12-03 阻塞已解除，未由本 change 重启或重配用户部署。

- 实现候选 tree：`cc61164e3bedf4d6bda5aefb39a823200b97096c`，通过独立 Git index 记录，不修改当前分支/index，不创建提交。
- 不可变候选测试镜像：`sha256:647da1eaa55a61628c868bb6c09e4497524756f91e8445f752244a2f1b56d6b6`。
- `knowledge-manifest.json` SHA256：`0c8efd35baaa14db83dcda75e7e31f8c7ba27b689f13b94c3654457fa137b101`。
- `manifest.yaml` SHA256：`2d25008e683ab2a8abc3a2b344848e579ce324746e949cbbba736da61886bcb0`。
- `scanner-manifest.json` SHA256：`d67d88500773f8f408e52abfec6f091208c85e546525149f14a1eb67cbf8e72e`。
- 此候选完整回归 328 项通过，但随后的规模检查发现证据链预算异常，因此不能作为最终验收版本；修复后另行记录候选，见下节。

完整入口命令（工具目录）：

```powershell
docker run --name rvport-kb-branch-proof-acceptance-1204 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-proof-reports,target=/tmp rvport-kb-branch-proof-test:local
```

整体单元门禁 1074 项通过，217 个自有源码文件纳入统计，包含未加载模块。范围为 `kb_scanner`、`scripts`、`tools`；测试夹具/驱动、未部署 archive、生成知识数据和容器第三方依赖按既有分类不纳入业务整体，驱动另有隔离单元门禁，新规模驱动位于 `tools` 因而纳入整体及逐模块检查。没有降低阈值或新增业务代码排除项。

| 整体/受影响模块 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| 整体 | 97.66% | 94.93% |
| analyzers/branch_selection | 99.10% | 91.94% |
| analyzers/build_selection | 98.80% | 95.19% |
| analyzers/cmake_selection | 100.00% | 98.00% |
| analyzers/macro_session | 100.00% | 100.00% |
| classifiers/branch_selection | 100.00% | 100.00% |
| classifiers/migration | 100.00% | 100.00% |
| frontends/build/cmake/flow | 100.00% | 100.00% |
| frontends/build/cmake/project | 99.20% | 95.08% |
| projection/v2/branch_selection | 100.00% | 100.00% |
| projection/v2/chain | 98.59% | 96.74% |
| projection/v2/mapper | 97.22% | 100.00% |
| tools/test_branch_selection_scale | 98.48% | 95.83% |

整体原始报告：工具目录 `.migration-reports/branch-proof-1203/overall-final/{summary.json,coverage.json,html/}`。原始容器输出在同目录 `default-acceptance.log`；统计完成不代表仍在执行的完整回归、规模和 Compose 已通过。

### 场景与测试映射

| 规格场景 | 单元测试及登记 | 独立组件/业务验收 |
|---|---|---|
| 本地明确宏、无 recipe、调用/类型/汇编/宏终端、三值与 first-match | `test_branch_selection`、`test_macro_session`；source-chain/build-selection inventory | `test_branch_selection_component` 直接、本地及 CMake 正反例 |
| TU、target、重复 include、目标身份、全部适用配置排除、伪造 proof | `test_branch_selection`；source-chain/build-selection/classification inventories | 多 target 活动/inactive 分离；规模驱动多 TU/target 嵌套场景 |
| 未知 include、恢复、循环、缺失特性宏、-march 不补造宏 | `test_macro_session`、`test_branch_selection`；source-chain/build-selection inventories | 本地头恢复与未知特性宏组件对照 |
| CMake 可能/确定终止、外部 option、继续路径、跨 include 64 状态预算 | `cmake/test_continuation`、`test_project`、`test_graph`；source-chain/build-selection inventory | 真实 parser 的 option/FATAL_ERROR 与独立 CPU 选择 |
| 原始事实、分类、证据、V1/V2、双语、单配置不伪造冲突 | `test_branch_selection_projection`、`test_branch_selection`；schema-v2/projection/classification 相关 inventory | `test_bilingual_suggestions`、`test_compatible_cutover_differential`、新 CLI 组件 |
| 800 引用索引复用、有界关系、规模驱动失败路径 | `test_branch_selection`、`test_branch_selection_scale`；source-chain inventory | 两个 800 引用场景，各旧版/候选三次实测 |
| 缺映射、报告缺失、未加载文件、覆盖率不足 | 既有 `tests/unit/runner`、覆盖率驱动测试继续由默认入口运行 | 默认全量入口，不仅调用新增定向测试 |

输出差异已按字段审查并记录在 `tests/fixtures/branch-selection-report-differential.json`，仅更新对应两组当前回归摘要。原始事实/结论/既有边保留，增加定义和守卫关系、未知 include 诊断。历史账本和 Clang/GCC 知识数据不变。CMake 的可能拒绝引用现指向明确拒绝事件；缺失父事件或普通未知事件不能通过伪造 possibleRejections 获得安全证明。

## 规模问题修复与最终候选

首轮规模检查失败，未降低门槛：800 条引用共享祖先守卫时，每条查询会遇到其他引用的重复守卫关系，触发 32 路径展示预算，报告约 96 MB。引用分类正确仍不代表链路验收通过。

修复在 `projection/v2/source_chain.py`：为分支关系建立按引用身份的入边/出边索引，查询仅合入当前引用及其宏调用身份的关系，既有宏展开与普通关系保持原规则。800 引用单元案例验证两个端点引用分别仅访问自身两条选择边；宏实参仍能追溯自己的调用与守卫。保留所有预算、引用数和严格性能断言。另将局部活动宏对旧分类的覆盖限制为“架构宏名称推测”，不能推翻独立枚举排除结论。

修复后的开发规模复验通过：本地守卫旧版/候选中位 5.286/7.948 秒，多 TU/target 嵌套为 7.009/9.725 秒。两组每次均为 800 引用；本地 800 inactive，多 target 0 inactive 且各两种配置；无链路截断。此结果用于确认修复，最终不可变镜像仍独立复跑。

- 最终实现候选 tree：`47c649792ca25b770d31cd58eecb7bb101baf622`。
- 最终测试镜像：`sha256:cb1f783a39d07fd5b2aa20d38bfaae8f6e48fb54c207266208d4028e8fa6fbbb`，标签 `rvport-kb-branch-proof-test-final:local`。
- 整体门禁 1075 项通过，217 个自有源码文件，整体行 97.6658%、分支 94.9458%；新增受影响的 `projection/v2/source_chain.py` 为 99.4764% / 96.9388%。其余受影响模块继续达到至少 90%。
- 最终原始入口日志：`.migration-reports/branch-proof-1203/default-final.log`。整体摘要临时导出为 `final-summary.json`；完整验收结束后导出最终覆盖率、性能及 Compose 证据。
- 知识 manifest 摘要与首轮一致。此 tree 之后只填写验收文档，不更改实现和测试；若继续改代码，重新记录候选并验证。

## 2026-12-04 默认门禁及正式规模验收通过

此前 `47c649...` 候选的全量入口最终因独立测试清单缺少新 source_chain 模块及 higherLayers 字段而失败；已补齐清单和合同断言，没有删除测试、降低阈值或改业务逻辑。以下取代此前的“最终”候选记录。

- 已验证 tree：`2118b11466277effb0b83716bdb543c85c7581e8`；之后仅更新任务和验收文档。
- 测试镜像：`rvport-kb-branch-proof-accepted:local`，`sha256:5b929c2f6ef5a4c9c6990d5aa57be475c25ab6e62f0b4dbdac0d36bfe2d5a7a2`。
- 镜像由独立 index 的 Git tree 导出 ZIP 构建，避免把嵌套临时报告和验收凭据复制进镜像。源码、测试和锁文件来自该 tree。
- 默认入口退出 0：1075 项整体单元测试通过；全部独立门禁通过；328 项完整回归通过（311.954 秒）。整体统计 217 个自有源文件，行 97.6658%、分支 94.9458%；受影响模块见上述表，另 source_chain 为 99.4764% / 96.9388%。全部至少 90%。
- 主机证据均位于工具根 `.migration-reports/branch-proof-1203/`：`default-accepted.log`、`overall-accepted/{summary.json,coverage.json,html/}`、`coverage-accepted/` 中的 16 份独立覆盖率 JSON。

实际命令（仓库根，构建上下文为上述 tree 的干净导出）：

```powershell
docker build --builder kiri-build --target kb-scanner-test -t rvport-kb-branch-proof-accepted:local -f tools/kb-scanner/.migration-reports/branch-proof-1203/compose-clean-accepted/tools/kb-scanner/Dockerfile.test tools/kb-scanner/.migration-reports/branch-proof-1203/compose-clean-accepted
docker run --name rvport-kb-branch-proof-accepted-1204 --network none --cpus 2 --memory 4g --mount type=volume,source=rvport-kb-branch-proof-reports,target=/tmp rvport-kb-branch-proof-accepted:local
docker run --name rvport-kb-branch-proof-scale-verified-1204 --network none --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-proof-reports,target=/tmp --mount type=volume,source=rvport-kb-branch-proof-baseline,target=/baseline,readonly rvport-kb-branch-proof-accepted:local tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/branch-scale-verified
```

正式性能验收：同一镜像依赖和 2 CPU/2 GiB，每场景旧版和候选各三次，无其他并行构建。每次 800 条引用、证据链均未截断，本地全部 inactive，多 target 保留两种配置且不合并为 inactive。

| 场景 | 旧版中位秒 | 候选中位秒 | 比值 | 两版最大 RSS KiB |
|---|---:|---:|---:|---:|
| 本地宏守卫 800 引用 | 5.51 | 7.09 | 1.29 | 552392 |
| 多 TU/target 嵌套 800 引用 | 7.15 | 8.24 | 1.15 | 625408 |

两组均低于两倍及 60 秒门槛，内存低于 2 GiB。结果导出 `scale-verified/performance.json`，完整输出 `scale-verified.log`。首次正式启动使用了错误的 `/baseline` 路径，在模型/扫描业务前失败；改为真实 `/baseline/tools/kb-scanner` 后上述完整流程通过，失败日志保留。

### Compose 与资源清理进度

初次完整 Compose 构建在前端编译和后端 npm 安装阶段遇到 Kiri 管道消失及 EOF，宿主 PowerShell 同时报告 OutOfMemoryException；没有证据将其归因于 Scanner。未执行 up，业务验收仍未完成。Kiri 后续恢复可用，本 change 未主动重启。现改为逐服务构建，再执行完整 Compose build 和一次 up --wait；现有 builder 限制为 2 CPU / 8 GiB，内部 max-parallelism=2。不得将初次失败当通过。

用户要求删除用完的临时容器与不用的镜像：规模报告已导出，剩余规模容器已删除，早期 base/test/test-final 三个镜像已删除。最终测试镜像和独立应用镜像保留至消费验收完成后删除；不执行全局 prune，不触及现有用户容器或镜像。

## 最终 Compose 与清理验收

2026-12-04：全部剩余验收通过。保持 dev，仅修改 tools/kb-scanner；没有提交、推送或自动归档。

先逐服务执行 minio、frontend、backend 构建以控制峰值，再在仓库根执行完整默认服务 build，最后只执行一次 up --wait；均退出 0：

```powershell
$env:COMPOSE_BAKE='false'
$a='tools/kb-scanner/.migration-reports/branch-proof-1203'
# 预构建按 minio、frontend、backend 依次执行；以下为最终完整验收命令。
docker compose --parallel 1 --env-file "$a/compose.env" -f docker-compose.yml -f "$a/compose.override.yml" build --builder rvport-local-builder
docker compose --env-file "$a/compose.env" -f docker-compose.yml -f "$a/compose.override.yml" up -d --wait
```

Compose 采用上述 tree 的干净导出上下文、专用 294xx 端口、project/network/volumes 和临时账号。未挂载 Docker socket、用户数据卷或真实 SSH，不配置真实模型。七个默认服务启动检查通过，Worker 完成实际任务。日志首次初始化有数据库锁表不存在的 Liquibase 探测记录，后续迁移完成；没有未解决的运行异常。

应用镜像（清理前记录）：

- backend：`sha256:e739df6f7a2080f4cc13181d6f6a674f044ca9e7b5f6bd763024a3c351077bc0`
- frontend：`sha256:ec528c832ab0490c03e9b1187d8cd396b5056a5109f27e429d67df85b05df5cd`
- minio：`sha256:394f3bebb1e5bf2385f6215054be5f4a075acc14675c451e65a01fc1ad0b91d5`

### 业务消费实测

验收客户端只读复用仓库现有 HTTP 客户端，在最终工具镜像、独立网络中执行 `.migration-reports/branch-proof-1203/compose-smoke.py`。首次脚本密码超过接口 16 字符上限，修正为 14 字符并使用新会话后通过；未修改后端校验规则。

- 项目：`2e1fe569-8ef8-4b44-beb5-e1c7072ebf27`。
- 扫描任务：`af419bac-2c7b-441f-bbd8-4e9dbe42f146`，SUCCEEDED；扫描结果：`5d4d0908-4e82-49f1-ba9a-97d5efb1c07c`。
- 普通报告任务：`234c19de-0d36-4d65-adab-863a4ee8b56e`，SUCCEEDED；报告：`57a7133a-c80e-4ead-9bf6-c49e3d950d41`。
- `USE_RVV=1` 的 else 引用为 inactive/actionable=false/blocking=false，原因 `source-branch-statically-excluded`。
- `USE_RVV=0` 的活动引用和缺少 `__riscv_v_intrinsic` 证据的引用仍保留 partial/actionable=true，不伪造目标编译或测试通过。
- 三项原始结论在报告条目 originalSnapshot 中逐字段一致。普通报告仍按既有后端规则保留三项待复核；本工具 change 不修改后端草稿默认处置。

### 导出及清理

工具根 `.migration-reports/branch-proof-1203/` 保留：

- `overall-accepted/`、`coverage-accepted/`、`default-accepted.log`：整体及全部独立单元/覆盖率和完整回归证据。
- `scale-verified/`：两个规模场景、旧版/候选各三次的原始报告、输出和 performance.json；`branch-ledger/`：字段差异审校证据。
- `compose-build-*-retry.log`、`compose-build-verified.log`、`compose-up.log`、`compose-health.jsonl`、`compose-services.log`、`compose-smoke.log`、`compose-business.json`、`compose-images.txt`：完整构建、七服务、业务和版本证据。
- `compose-cleanup.log`、空的 `remaining-containers.txt` 和 `remaining-images.txt`：清理证据。

按用户要求，已删除本次所有剩余临时容器、独立 Compose 七服务容器、项目网络、七个项目卷、两个测试卷，以及本次四个工具测试镜像和三个应用镜像；没有全局 prune。已有用户 RvPort、fisheye、daily-intel 容器与共享 builder 保留。凭据/日志/原始报告均在忽略目录，不纳入公开源码。

最终质量结论：1075 项整体单元、328 项完整回归、全部独立门禁和逐模块 90% 行/分支门槛通过；两个 800 引用规模场景通过；完整 Compose 和真实消费流程通过。静态排除仍不等于真实 RISC-V 构建和测试成功。OpenSpec 严格校验、变更范围与知识资产未改检查完成。

## 验收重新打开
2026-12-04 用户真实组合复验发现 include 搜索与分类一致性缺口，原通过记录仅代表当时范围；当前新增任务及最终验收未完成，不可归档。

## 2026-12-04 真实样例核对

- 只读取得原编译数据库：14 项中唯一根外项为 `/usr/share/cmake/Modules/CMakeCXXCompilerABI.cpp`（索引 6），属于 CMake 编译器探测源；其余源路径在绑定源码根下。根外拒绝符合安全契约，不应按 basename 放宽，也不是 `src/vectorcalc.cpp` 的映射错误。
- 独立工具容器扫描同一固定源码副本：26 项保留；6 个向量类型由 complete/blocking 调整为 partial/nonblocking，最终 17 partial、4 unknown、4 inactive、1 complete。该次为源码扫描，不冒充原始带数据库调用的完全重放。
- 项目头文件 include 路径已贯通。系统头和目标编译器特性宏仍无完整证明，因此不承诺全部归零；CMake `-march=rv64gcv` 不能生成 `__riscv_v_intrinsic` 事实。
- 真实 parser/CLI 对照：项目头文件显式定义 RVV 特性时，间接 TARGET_RVV 守卫下的 AVX 类型和调用均 inactive；缺少定义或显式 AVX 反例均不被错误排除。
- include 的引号/尖括号通过前端 `includeSpelling` 保留；普通 target 路径按自身、链接传递顺序搜索。当前尚未建模 BEFORE/AFTER/SYSTEM 重排，保留 `cmake-include-order-unsupported` 并降级，不猜测目录优先级。

## 2026-12-04 新候选完整测试

- 候选 tree：`cd361ebb882ba0126d0c7005b0a861a573f88ac1`，镜像 `rvport-kb-branch-followup-final:local` / `sha256:636bd6f5503833bc488fde8764c045ceb435b72a36f6ba938ff5df30a564b125`。后续仅更新文档勾选和验收结果。
- 从该 tree 导出干净上下文后构建 `Dockerfile.test`，未将运行数据或 `.migration-reports` 放入镜像。以 `--network none --cpus 2 --memory 2g` 运行默认 `tests/run_container_tests.py`；完整容器退出 0。
- 整体隔离单元 1,081 项通过，整体行 97.6720%、分支 94.9670%；全部独立门禁通过；完整组件/合同回归 329 项通过（237.466 秒）。
- 统计范围：217 个自有执行模块，纳入未加载的 kb_scanner/scripts/tools；排除项沿用清单中的第三方、测试夹具、归档快照及非执行规则数据，未新增业务排除。
- 本轮关键模块行/分支：macro_session 100/100；macro_records 100/100；CMake project 99.2126/95.1613；CMake usage 99.0385/94.8276；migration classifier 100/100；branch_selection analyzer 99.1228/92.1875；branch_selection classifier 100/100。
- 原开发态挂载容器仅用于迭代诊断，后续中止并删除；其报告不代替本候选完整运行。
- 报告：`tools/kb-scanner/.migration-reports/branch-proof-1203/followup-final-reports/`，整体 `kb-source-chain-unit/summary.json`、`coverage.json`、`html/`，各独立门禁 JSON 同目录；完整日志 `followup-final-unit.log`。

实际命令（仓库根；候选导出上下文见上文）：

```powershell
docker build --builder kiri-build --target kb-scanner-test -t rvport-kb-branch-followup-final:local -f tools/kb-scanner/.migration-reports/branch-proof-1203/followup-clean/tools/kb-scanner/Dockerfile.test tools/kb-scanner/.migration-reports/branch-proof-1203/followup-clean
docker run --name rvport-kb-branch-final-unit --network none --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-final-reports,target=/tmp rvport-kb-branch-followup-final:local
docker cp rvport-kb-branch-final-unit:/tmp tools/kb-scanner/.migration-reports/branch-proof-1203/followup-final-reports
```

### 新候选规模回归

- 原版采用 HEAD 的 tools/kb-scanner 导出副本，复制到独立 Docker volume；候选采用上述固定镜像。两者在同一容器、2 CPU/2 GiB 限制下分别三次运行，避免宿主目录读取差异。
- local 800 引用：原版中位 4.2537 秒，候选 4.9742 秒，1.1694 倍。
- multi-tu-target-nested 800 引用：原版 5.5519 秒，候选 6.1441 秒，1.1067 倍。
- 候选最大峰值 625492 KiB；每次保留 800 引用，单配置全 inactive、多配置不全部 inactive，证据链均无截断。全部时间/内存/语义门禁通过。
- 报告：`tools/kb-scanner/.migration-reports/branch-proof-1203/followup-scale-accepted/performance.json`。首次宿主挂载尝试已停止，不作为性能结论。

```powershell
docker run --name rvport-kb-branch-final-scale --network none --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-followup-baseline,target=/baseline,readonly --mount type=volume,source=rvport-kb-branch-final-reports,target=/tmp rvport-kb-branch-followup-final:local tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/followup-scale-volume
```

### 新候选完整 Compose、业务验收与清理

- 使用独立 project `rvport-kb-branch-proof-1203`，专用端口、network 和 volumes。按 minio/frontend/backend 顺序构建后，从仓库根执行完整默认 Compose build（成功），再以一次 `up -d --wait` 启动所有默认服务（成功）。
- 新 backend/worker 镜像 `sha256:4d0062ba41a9069ad3bf478bfa2954a08337d54f3066366d3be014899e23937d` 含固定候选工具。API、frontend、PostgreSQL、RabbitMQ、Redis、MinIO 均 healthy；Worker running 并实际领取任务。日志无 ERROR、FATAL 或异常堆栈。
- 五个源文件覆盖局部明确排除、局部活动、缺失特性宏、CMake 项目头间接未知、另一 target 同名头明确 RVV。仅用临时本地账号和源码归档，不连接 SSH 或模型。
- 扫描任务 `0608f941-bd98-4bfe-82d7-d28d63f62ae0` 成功；普通报告任务 `7c4c85ce-7cfd-44f8-b494-73e557bb75ab` 成功；报告 `a6e594d5-3703-43a3-83d2-6aa1f47bcd4a`。
- 逐项校验五个 intrinsic 及两个向量类型：明确 RVV 为 inactive；缺失特性宏的类型和调用为 partial/unknown、blocking=false；报告 originalSnapshot 中结论与扫描结果完全一致。两个 target 的同名头没有串用。
- 证据：`followup-compose-build.log`、`followup-compose-up.log`、`followup-compose-health.json`、`followup-compose-business.json`、`followup-compose-services.log`，均在 `.migration-reports/branch-proof-1203/`。
- 导出报告后已删除全部本次临时容器、独立 Compose network/volumes、三个测试专用 volume、两枚工具测试镜像及三个 Compose 镜像标签。命名资源复查为空，清理记录 `followup-cleanup.log`。
- 用户现有 API/Worker 仍运行原 `be525986...` 镜像，没有更新用户部署、回写历史扫描或修改远程环境。本次修复只影响之后使用新工具产生的结果；实际原样例仍有 26 条原始事实，不能把缺失目标输入的部分结论包装为零问题。

实际命令（仓库根；环境文件只含独立验收配置，不入公开源码）：

```powershell
$env:BUILDX_BUILDER='rvport-local-builder'
docker compose --env-file tools/kb-scanner/.migration-reports/branch-proof-1203/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/branch-proof-1203/followup-compose.override.yml build
docker compose --env-file tools/kb-scanner/.migration-reports/branch-proof-1203/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/branch-proof-1203/followup-compose.override.yml up -d --wait
docker compose --env-file tools/kb-scanner/.migration-reports/branch-proof-1203/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/branch-proof-1203/followup-compose.override.yml down --volumes
```

所有 46 项任务完成；本轮未 sync、archive、commit 或 push。下一阶段为用户授权后的规范同步和归档。


## 2026-12-04 新增需求状态（优先于此前完成结论）

自动候选准入、summary 计数及工具 HTML 分区尚未实施。任务 7.1–7.5、8.2–8.3 已重开，新增第 10 组任务；此前 46 项完成及覆盖率数字仅作为历史证据。本次仅更新规划文档，未执行代码测试；需重新跑当前候选全部单元、90% 行/分支、规模及独立 Compose 后方可声明验收完成。后端配套消费由其独立 change 验收。

## 2026-12-07 新增约束传播需求状态（当前状态）

本次仅更新 proposal、design、规格和任务，新增第 11 组 12 项未完成任务。只读证据确认 vectorcalc.cpp:63–65 的 cpuid 在当前目标 riscv64 配置仍为 partial/actionable=true/blocking=false、archReachability=unknown；部署中的 branch_selection、macro_state、macro_session 与调查源码摘要一致，不能用镜像陈旧解释此案例。

范围按用户澄清限定为必要架构约束与条件宏来源传播，不建立编译器宏定义或特性可用性假定，不进行编译器探测。固定旧消费夹具 26/21/4/1 保留，但不再作为新版真实源码扫描的固定计数。当前变更仍未完成实施和最终验收，不能 sync/archive；本轮纯文档校验不适用代码覆盖率，后续须重新执行当前候选的完整门禁。

## 2026-12-07 实施与当前候选验收（取代上文规划状态）

用户实施澄清：扫描可能不是完整项目，未解析头可能定义相关宏，因此原 vectorcalc 结构必须保留未知。源码闭合正例与原结构反例分别验证，不把编译器宏赋值、删除系统头或忽略外部初始状态作为排除条件。

### 实现与逐项账本

| 场景 | 结果与证据 |
|---|---|
| 来源闭合的条件宏：先 undef，再在 x86_64 && AVX2 路径定义，之后间接使用 | riscv64 下 cpuid、向量类型及 intrinsic 为 inactive；使用点保留条件来源和 architecture-constraints-v1；不进入候选 |
| 原 vectorcalc 项目头、条件系统头及 cstdint/stdexcept，12–18 定义、57 使用、63–65 cpuid | 未解析头与不完整初始来源保留 partial/unknown、actionable=true、blocking=false；原行号及事实保留 |
| 没有初始 undef，或明确外部/源码定义项目宏 | 不宣称所有定义仅来自 x86 路径，保留候选 |
| 两个 target、四个 TU、同名条件别名及反向宏覆盖 | 各使用点隔离；只要一个适用配置仍活动或未知，就保留候选 |
| 缺失头、畸形表达式、未知 recipe、架构宏重定义、-D/-U 顺序 | 隔离单元与真实 CLI 正反例通过；不使用编译器/系统头无副作用假定 |
| 64/65 条件替代、4096 公式节点、32 层别名深度 | 阈值和超限均验证；实际访问量及上限分别诊断，预算耗尽不发布子集排除证明 |
| 原始记录与默认候选 | kb-candidate-v1；26/21/4/1 固定消费夹具通过，未知/非法/矛盾保留；原始 JSON 不删记录，HTML 候选展开、排除/提示折叠 |
| 静态排除与构建完整性 | 修正评估器把源码 selects 关系误算成 build completeness 的问题；独立构建证据仍有效，compiled/testsExecuted 均不被伪造 |

真实 CLI 覆盖见 `tests/test_architecture_constraint_component.py`；隔离单元见 `tests/unit/test_architecture_constraints.py`、`test_candidate_selection.py`、`classification_assessment/test_assessor.py` 及既有分支/宏/投影单元。所有新增模块已登记独立门禁映射。

### 固定源码与完整测试

- 验收快照 tree：`96ffad6089b58c1fc4228d737c754284d1ecea65`，工具子树：`49a92d4d920aefb33fb4266a76e8e8a9e890c744`；从临时 Git index 导出，未改真实 index 或 dev 分支。测试后仅补充文档及任务状态。
- 镜像 `rvport-kb-constraints-final:1207`，ID `sha256:6ff03c195bf7395958b8ee2e53ad5a6464ac9364f4395ba6901f81cb88372ed2`。使用固定镜像源码执行，未将宿主工作区挂载作为最终测试输入。
- 默认 `tests/run_container_tests.py` 退出 0；整体隔离单元 **1,101 项通过**，全量 CLI/组件/合同回归 **333 项通过**（296.995 秒），所有独立子门禁通过。
- 纳入未加载的 `kb_scanner`、`scripts`、`tools` 共 **219 个自有执行模块**。整体行 **97.6913%**、分支 **95.0163%**，受影响模块和适用独立子集均 >=90%。排除项沿用 inventory：第三方、测试夹具、非部署 archive、非执行 rulesets 数据；没有新增业务排除或降低门槛。

| 关键模块 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| architecture_constraints | 98.59% | 96.43% |
| macro_session | 100% | 100% |
| branch_selection 分析器 | 99.21% | 94.44% |
| branch_selection 分类/投影 | 100% | 100% |
| candidates | 100% | 100% |
| migration 评估器 | 100% | 97.06% |
| test_branch_selection_scale 驱动 | 98.59% | 96.15% |

报告根为 `tools/kb-scanner/.migration-reports/constraints-1207/`：`final-unit.log`、`final-summary.json`、`final-coverage/coverage.json`、`final-coverage/html/index.html`、`final-subsets/`（16 个独立覆盖率 JSON），以及 `final-tree.txt`、`final-tool-tree.txt`、`final-image.txt`、`executable-manifest.json`。

开发态首次完整测试发现旧快照和新增模块清单断言未更新，不能作为最终通过证据。对固定 8 份 V1/V2 报告及 5 份兼容矩阵逐字段比较后，仅接受 issues 候选计数、V2 summary 可选扩展及日志计数行的变化；原始发现、结论、证据、知识出处与 readiness 完全一致。期间发现并修正 build completeness 误判后重新生成、核对。审校记录保留于 `tests/fixtures/branch-selection-report-differential.json` 的 candidateSemanticsReview。architecture-enum 的 V1 在新旧工具中完全一致，其历史摘要未对上旧重放结果；本次保留该历史摘要，不将无关旧差异混入更新。

实际命令（仓库根；导出目录为工具专用忽略目录）：

```powershell
docker build --builder rvport-local-builder --target kb-scanner-test -t rvport-kb-constraints-final:1207 -f tools/kb-scanner/.migration-reports/constraints-1207/final-context/tools/kb-scanner/Dockerfile.test tools/kb-scanner/.migration-reports/constraints-1207/final-context
docker create --name rvport-kb-constraints-final-unit-1207 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --memory-swap 2g --mount type=volume,source=rvport-kb-constraints-final-reports-1207,target=/tmp rvport-kb-constraints-final:1207
docker start -a rvport-kb-constraints-final-unit-1207
docker cp rvport-kb-constraints-final-unit-1207:/tmp/kb-source-chain-unit tools/kb-scanner/.migration-reports/constraints-1207/final-coverage
```

### 三组规模验收

旧版为上轮验收 tree `cd361ebb882ba0126d0c7005b0a861a573f88ac1` 的固定工具快照，复制到独立 volume；候选来自上述镜像。在同一容器依赖、2 CPU/2 GiB、无网络条件下，每组旧版和候选各三次。

| 800 引用场景 | 旧版中位秒 | 候选中位秒 | 倍数 | 候选语义 |
|---|---:|---:|---:|---|
| local | 6.0302 | 7.1944 | 1.1931 | 800 条排除，1 个配置 |
| multi-tu-target-nested | 7.2159 | 7.1294 | 0.9880 | 0 条全配置排除，2 个配置 |
| multi-tu-conditional-alias-override | 6.1017 | 6.3717 | 1.0443 | 400 条排除、400 条保留，2 个配置 |

全部符合中位不超过基线两倍且不超过 60 秒，候选最大峰值 564820 KiB <2 GiB；18 次均保留 800 引用且证据链无截断。额外检查 9 份候选完整报告的 raw = candidates + excluded + hints、summary 一致性及 compiled/testsExecuted=false，通过。报告位于 `final-scale/performance.json`、`final-scale/candidate-counts.json`，同目录保留每次原始报告、诊断与资源数据。

```powershell
docker run --name rvport-kb-constraints-final-scale-1207 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --memory-swap 2g --mount type=volume,source=rvport-kb-constraints-baseline-1207,target=/baseline,readonly --mount type=volume,source=rvport-kb-constraints-final-reports-1207,target=/tmp rvport-kb-constraints-final:1207 tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/constraint-scale
```

### 独立 Compose 与收尾

独立项目 `rvport-kb-constraints-1207` 已完成全部默认服务构建及一次 `up -d --wait`。API、前端、PostgreSQL、RabbitMQ、Redis、MinIO 健康，Worker 正常运行（没有配置 healthcheck）。使用专用端口、网络、数据卷和临时账号，无真实 SSH、模型调用或用户工作目录挂载；当前用户测试环境未更新。

Compose 输入来自 HEAD `062b7e663657880987b6ec36f1e3eee1dc90b718` 加当前配套后端快照和上述最终工具快照。仅在工具忽略目录准备快照，没有修改后端源码；其他工具和前端使用 HEAD，避免混入无关工作区修改。后端快照清单 `backend-snapshot-manifest.json` 的 SHA256 为 `7725c31289f10db36a335dea80748b90f39270513fe2af2a51f2457bc7b50862`；后端镜像 ID 为 `sha256:cd8041f14d5beea5099b70ee2de595173e89c03e20bf860035130435d2c4b414`。运行中对 architecture_constraints、macro_session、candidates、migration 四个关键文件校验，全部与最终工具测试快照一致。

固定业务项目 `66a7e206-4417-45da-8c7d-9615a35fc094`：首次扫描 `f06a35e7-243d-46eb-b585-0c349a4c51ae` 产生 raw=19、candidates=9、excluded=10、hints=0，其中 uncertain=8、blocking=1。来源闭合 cpuid 被排除；原结构的未解析头及显式覆盖 cpuid 保留 partial/unknown。默认候选、排除、提示和全部审计查询计数守恒。标准报告 `d35e1d10-13e1-4251-bee3-d6f67af47934` 自动纳入 9 条候选，报告阶段人工确认后清单为 9 条，没有增加 KB 人工复核步骤。重扫 `c47b7773-2172-4dd8-9720-40c1c00712e4` 成功，旧扫描记录内容不变，旧报告仍可读取。

业务验收容器退出 0；`compose-business.json` 的 passed、rawScanPreservedAfterReview、historicalReportReadable 均为 true。日志仅发现空库首次 Liquibase 查询锁表时的 PostgreSQL 表不存在记录，随后成功获取锁并完成 129 个 changeset，健康及业务均通过；没有扫描或报告业务异常。私有验收驱动首次使用过长临时密码收到 400，按现有密码长度约束修正后全链成功，未修改产品密码规则。

实际命令（仓库根，独立 override 指向固定快照）：

```powershell
$env:BUILDX_BUILDER='rvport-local-builder'
$env:COMPOSE_PARALLEL_LIMIT='1'
docker compose --env-file tools/kb-scanner/.migration-reports/constraints-1207/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/constraints-1207/compose.override.yml build
docker compose --env-file tools/kb-scanner/.migration-reports/constraints-1207/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/constraints-1207/compose.override.yml up -d --wait
docker compose --env-file tools/kb-scanner/.migration-reports/constraints-1207/compose.env -f docker-compose.yml -f tools/kb-scanner/.migration-reports/constraints-1207/compose.override.yml down --volumes
docker rm rvport-kb-constraints-final-unit-1207 rvport-kb-constraints-final-scale-1207 rvport-kb-constraints-compose-smoke-1207
docker network rm rvport-kb-constraints-1207-infra
docker volume rm rvport-kb-constraints-final-reports-1207 rvport-kb-constraints-baseline-1207
docker image rm rvport-kb-constraints-final:1207 rvport-kb-constraints-1207-backend:local rvport-kb-constraints-1207-frontend:local rvport-kb-constraints-1207-minio:local
```

完整构建、启动、健康、镜像、业务、运行时摘要与日志证据分别位于上述报告根的 `compose-build.log`、`compose-up.log`、`compose-health.jsonl`、`compose-images.txt`、`compose-business.json`、`compose-tool-hashes.txt`、`compose-services.log`。只导出必要验收报告，临时账号状态与会话所在数据卷已删除。Compose 网络首次因已退出验收容器仍占用而保留，删除该容器后已显式删除网络。所有本次临时容器、网络、卷与专用镜像均已清理，保留用户部署、共享基础镜像与原有 builder；未执行全局 prune。

本轮实现及验收完成，67 项任务全部完成。尚未执行 sync、archive、commit 或 push，下一阶段为经用户授权后的规范同步与归档。

## 2026-12-07 已知头策略及项目宏范围最终验收（本轮有效记录）

本节取代上一节 67 项历史完成结论，覆盖本次重开的任务及第 12 组。分支保持 dev，仅修改 tools/kb-scanner。未修改后端、前端、其他工具、远程或用户测试部署，也未执行 sync、archive、commit、push。

### 候选身份与范围

- 固定候选 Git tree：`4c8bf632813857d8dc024147e298e9719b0ac814`；工具子树：`245e6c6509351ad24c9b80eaca8151f636123696`。使用独立临时 index 导出，不修改用户 index。
- 候选测试镜像：`sha256:f18defadb87931a3095e242eb780b1d40b07149b8955738198737019fc407b85`，标签 `rvport-kb-known-headers-candidate:1207`。
- 规模与语义对照基线为此前已验收工具子树 `49a92d4d920aefb33fb4266a76e8e8a9e890c744`，不是旧镜像替代候选验证。
- 最终镜像不挂载当前源码；后续只补充文档、任务状态及逐项审校账本。可执行源码、测试与映射使用上述候选身份。
- 证据根：`tools/kb-scanner/.migration-reports/known-headers-1207/`；运行数据不提交。保留测试、规模、差异和 Compose 导出报告；临时凭据和 Docker 资源已删除。

### 实现及逐项语义

共享策略 `normalization/known_headers.py` 提供版本 `known-header-scope-v1`。标准头精确匹配，架构头复用现有生成知识；没有改动知识资产、推定编译器宏、调用编译器或推断特性支持。项目同名头优先，无后缀的标准头同名文件也可解析；未知高优先级路径、越界、不可读及未收集项目文件不能绕过为标准头。项目初始宏范围仅纳入有来源的普通全大写名称，库、实现保留及归属不明名称仍初始未知；显式写入全部按顺序处理。缺失参数证据不能被当作没有参数。

保持原头、条件宏及 cpuid 63–65 行的固定 CLI 对照如下；完整 JSON、候选计数、位置和摘要见 semantic-baseline.json、semantic-candidate.json 及 tests/fixtures/branch-selection-report-differential.json 的 knownHeaderPolicyReview。

| 场景 | 基线 cpuid | 候选 cpuid | 解释 |
|---|---|---|---|
| 原 vectorcalc 结构，cstddef/cstdint/stdexcept、架构头、可解析项目头 | partial | inactive，非 actionable/非 blocking | 项目输入范围闭合，目标架构与定义来源互斥 |
| 缺失 vendor_config.h | partial | partial | 未知头名、include 位置及可能宏写入均保留 |
| include/cstdint 实际定义项目宏 | partial | partial | 解析项目同名头，实际覆盖阻止排除 |
| target_compile_definitions 显式定义项目宏 | partial | partial | 外部覆盖使来源不再仅属于 x86 分支 |

标准头出现在定义前后、引号与尖括号、未知目录优先、循环、预算、缺失参数证据、-D/-U、未知响应文件、多 TU/target、库宏、动态 include、无保护 x86 头均有正反例单元或组件验证。V1 trace、V2 inputScopes、HTML/log 保留同义双语范围；空扩展仍正常渲染。

8 份既有 V1/V2 报告及 5 个兼容矩阵新旧逐项无差异，未改写既有 golden；审校见 differences.json。静态 inactive 不表示 RISC-V 编译或测试成功；compiled/testsExecuted 保持 false。

### 单元、独立门禁与完整回归

固定候选镜像默认入口退出 0。隔离单元 **1115 项全部通过**，全量回归 **334 项全部通过**。默认 18 个独立门禁全部通过，未跳过失败测试或降低阈值。首次开发阶段发现空扩展渲染异常及共享策略误放 core 的边界问题，已修复并以最终完整入口重新验证。

整体覆盖率统计 `kb_scanner`、`scripts`、`tools` 中全部自有 Python，包含未加载文件，共 221 个源码文件。排除仅为测试/夹具、非部署 archive、非执行规则数据和容器安装的第三方依赖，具体清单在 final-summary.json。整体 **行 97.7067%，分支 95.0603%**，全部登记模块及独立子集达标。关键受影响模块如下：

| 模块 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| normalization/known_headers.py | 100.00% | 100.00% |
| analyzers/macro_session.py | 100.00% | 100.00% |
| analyzers/branch_selection.py | 99.24% | 95.95% |
| analyzers/build_selection.py | 98.81% | 95.19% |
| frontends/cpp/workspace.py | 96.74% | 97.37% |
| projection/v2/branch_selection.py | 100.00% | 100.00% |
| projection/input_scope.py | 100.00% | 100.00% |
| projection/mapper.py | 99.33% | 94.74% |
| projection/renderers.py、projection/v2/renderers.py | 100.00% | 100.00% |
| tools/test_branch_selection_scale.py | 98.65% | 96.15% |

实际构建工作目录是证据根的 context（固定仓库树），执行：

```powershell
docker build --builder rvport-local-builder --target kb-scanner-test -t rvport-kb-known-headers-candidate:1207 -f tools/kb-scanner/Dockerfile.test .
docker volume create rvport-kb-known-final-reports-1207
docker run --name rvport-kb-known-final-unit-1207 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-known-final-reports-1207,target=/tmp rvport-kb-known-headers-candidate:1207
docker cp rvport-kb-known-final-unit-1207:/tmp ../final-reports
```

完整记录为 final-unit.log；机器汇总 final-summary.json；JSON/HTML 和全部独立覆盖率数据在 final-reports，整体 HTML 入口为 final-reports/kb-source-chain-unit/html/index.html。开发阶段报告不替代上述最终证据。

### 规模回归

同一固定候选依赖环境，独立 2 CPU/2 GiB、无网络、只读基线，三个场景各 800 引用、旧版和候选各三次，共 18 次。包含重复已知头、项目同名覆盖、多 TU/target 及条件别名。全部引用保留，无预算截断，配置数及候选/排除语义均正确。

| 场景 | 基线中位秒 | 候选中位秒 | 比值 | 候选排除引用 |
|---|---:|---:|---:|---:|
| local | 7.306 | 6.002 | 0.821 | 800 |
| multi-tu-target-nested | 8.831 | 8.273 | 0.937 | 0 |
| multi-tu-conditional-alias-override | 7.941 | 6.737 | 0.848 | 400 |

最高候选峰值 564.204 MiB；均低于 2 GiB、中位 60 秒及基线两倍门槛。实际命令：

```powershell
docker volume create rvport-kb-known-scale-1207
docker run --name rvport-kb-known-scale-1207 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-known-scale-1207,target=/tmp --mount 'type=bind,source=D:/projects/RvPort/tools/kb-scanner/.migration-reports/constraints-1207/final-context/tools/kb-scanner,target=/baseline/tools/kb-scanner,readonly' rvport-kb-known-headers-candidate:1207 tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/branch-scale-final
```

退出 0，报告为 final-scale/performance.json，各次完整 JSON/HTML/log 及资源数据位于同目录；驱动本身的独立单元及覆盖率亦已通过。

### 独立完整 Compose

使用此前固定的配套后端快照（backend-snapshot-manifest.json）及其他模块提交快照，只叠加本次固定工具，未取入其他工具正在修改的代码。Compose 项目 rvport-kb-known-1207，独立网络、卷、297xx 端口和临时凭据；API、Worker 的工作区挂载替换为专用卷，未连接真实 SSH/模型。工作目录为证据根的 compose-context（独立完整仓库根）：

```powershell
docker compose --parallel 1 --env-file ../compose.env -f docker-compose.yml -f ../compose.override.yml -p rvport-kb-known-1207 build --builder rvport-local-builder
docker compose --env-file ../compose.env -f docker-compose.yml -f ../compose.override.yml -p rvport-kb-known-1207 up -d --wait --wait-timeout 240
```

完整构建退出 0；仅执行一次 up，7 个默认服务全部 healthy。镜像与运行源码摘要已核对：后端镜像 `85b002119628387dab8802ed44f024d876a8dc897197bdf354b55111f0e67b53`。运行中 known_headers.py 的 SHA-256 为 `1bbab9209789d82f30b01fe9e23aed07de10ea073dd82e50fc5ede36d8a602d0`，与候选一致。

通过真实 HTTP 导入固定源码、扫描、候选/审计视图、普通报告、人工处置及确认清单、再次扫描和历史读取。组合夹具为 **24 原始、10 候选、14 排除、0 提示、9 不确定、1 阻断**，报告和确认清单均为 10 项。原结构和显式 undef 的 cpuid 未进入报告；缺失第三方头及外部覆盖仍为候选。原扫描记录及历史报告仍可读取。这些数字只描述本次隔离夹具，不代表用户项目现有扫描条数。

证据：compose-build.log、compose-up.log、compose-health.jsonl、compose-images.txt、compose-tool-hashes.txt、compose-smoke.log、compose-business.json、compose-services.log。日志仅有全新数据库 Liquibase 首次查询锁表不存在记录，随后迁移、健康及业务均成功，无扫描/报告业务异常。

### 清理与交付边界

验收客户端、测试和规模容器均已删除，Compose 使用 down --volumes --remove-orphans 清理。全部本次专用卷、网络、五个镜像标签及其无用镜像已删除，没有全局 prune；临时凭据和临时 Git index 已移除。cleanup.log 和四份 remaining-*.txt 证明无剩余本次 Docker 资源。user-containers-before.txt/after.txt 对照无差异，用户容器 ID 和镜像未改变。

本次修复完成，下一阶段为经用户授权的 sync-specs 和 archive-change；不自动更新用户部署。

## 2026-12-07 剩余三类候选精度修复验收

证据目录：`tools/kb-scanner/.migration-reports/candidate-precision-1207/`（相对仓库根，忽略的本地验收资料）。只修改工具；本轮未更新用户部署、后端、前端或其他工具，也未提交或推送。

### 固定候选与语义差异

独立 Git index 固定仓库树 `732a5bbe8e5bd19ad27620d452cafd0e5b99e426`，工具树 `a4f66f760370ecfe48139f43b25a440872fa4961`；后续仅更新任务勾选和本验收记录。测试镜像 `rvport-kb-precision-final:1207` 的 SHA-256 为 `7e8ee79eb0dee1bb00815618924bfab0d29194909beff1b56dbaed4c39389cfb`，不挂载实时源码。基线为上一轮已验收的 known-headers-1207 固定工具。完整 Compose 使用同一工具快照，1174 个文件逐一核对一致；其他模块沿用上一轮固定配套快照，未纳入其他工具的在途修改。

自包含 vectorcalc 夹具保留真实源文件、CMake 和原行号，补齐最小项目头、入口与测试源，仅用于静态扫描，不声称其完成构建或测试。真实 CLI 前后对照：

| 指标 | 修改前 | 修改后 |
|---|---:|---:|
| 原始报告记录 | 26 | 25 |
| 候选 | 19 | 16 |
| 排除 | 6 | 7 |
| 提示 | 1 | 2 |
| 不确定 | 19 | 16 |
| 阻断 | 0 | 0 |

移出的三个候选分别为 `src/vectorcalc.cpp:57 defined(VECTORCALC_TARGET_AVX2)`、`CMakeLists.txt:45 -march=rv64gcv`、`CMakeLists.txt:62 tests/vectorcalc_tests.cpp`。16 条 RVV else 内 AVX 引用位置、符号和结论逐项相同；没有利用 #error 或假定 RVV 编译器支持来消除它们。ABI 与 march 原始参数作为明确目标意图保留，通用测试编译参数的不确定选择不再被错误升格为 x86 依赖。

`vectorcalc-differential.json`、`audit/vectorcalc-old/`、`audit/vectorcalc-new/` 保存完整对照。其他 8 份 V1/V2 报告和 5 个兼容矩阵经过逐字段审查：条件表达式补充终端证明及对应原因；状态、严重性、操作资格和原始定位不变；build-selection/workspace-escape 中各四个明确 RISC-V march 事实从未知转提示，未知动态值、x86 和 ctest 记录保留。审校断言通过后才更新当前摘要基线，账本见 `tests/fixtures/branch-selection-report-differential.json` 的 `candidatePrecision`。未重写知识资产。

### Docker 单元、覆盖率与完整回归

实际从仓库根执行（`$evidence` 为上述证据目录）：

```powershell
$evidence = 'tools/kb-scanner/.migration-reports/candidate-precision-1207'
docker build --builder rvport-local-builder --target kb-scanner-test -t rvport-kb-precision-final:1207 -f "$evidence/final-context/tools/kb-scanner/Dockerfile.test" "$evidence/final-context"
docker volume create rvport-kb-precision-final-reports-1207
docker run --name rvport-kb-precision-final-unit-1207 --network none --read-only --cpus 2 --memory 2g --cap-drop ALL --security-opt no-new-privileges:true --mount type=volume,source=rvport-kb-precision-final-reports-1207,target=/tmp rvport-kb-precision-final:1207
```

默认入口退出 0：**1119 项隔离单元、18 个独立门禁、336 项组件回归全部通过**。总体统计 221 个自有可执行文件，包括未加载代码；源范围为 kb_scanner、scripts、tools，未使用覆盖率忽略行。第三方依赖、数据/生成知识资产、非部署 archive、测试夹具/断言不计入产品源码，测试运行器另有独立门禁。真实 parser 组件用例不混入隔离单元覆盖率。

| 统计范围 | 行 % | 分支 % |
|---|---:|---:|
| 整体 | 97.7181 | 95.0909 |
| analyzers/macro_session.py | 100 | 100 |
| analyzers/branch_selection.py | 99.2537 | 95.9459 |
| analyzers/test_selection.py | 98.0000 | 94.7917 |
| detectors/build_selection.py | 100 | 100 |
| detectors/test_selection.py | 94.6667 | 97.3684 |
| classifiers/policy.py | 100 | 100 |
| projection/v2/suggestions.py | 100 | 100 |

全部受影响独立子集门禁也通过，没有降低阈值或缩小源码范围。证据：`final-full.log`、`final-unit-state.txt`、`final-summary.json`、`final-unit/source-chain/coverage.json` 和 `html/index.html`，以及 final-unit 下其他独立门禁覆盖率 JSON。

### 至少 800 引用规模门禁

实际运行命令（仓库根，基线只读）：

```powershell
$repo = (Get-Location).Path
docker volume create rvport-kb-precision-scale-1207
docker run --name rvport-kb-precision-scale-1207 --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-precision-scale-1207,target=/tmp --mount "type=bind,source=$repo/tools/kb-scanner/.migration-reports/known-headers-1207/context/tools/kb-scanner,target=/baseline/tools/kb-scanner,readonly" rvport-kb-precision-final:1207 tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/branch-scale-final
```

三组各 800 引用，基线和候选各重复三次，共 18 次扫描，退出 0。均无截断，原始引用数与多配置数量守恒。

| 场景 | 基线中位秒 | 候选中位秒 | 比值 | 排除引用 |
|---|---:|---:|---:|---:|
| local | 9.0272 | 6.6106 | 0.7323 | 800 |
| multi-tu-target-nested | 9.4224 | 8.0726 | 0.8567 | 0 |
| multi-tu-conditional-alias-override | 8.5698 | 6.7911 | 0.7924 | 400 |

最高候选峰值 564.1914 MiB，满足 2 GiB、中位 60 秒及基线两倍门槛。证据为 `final-scale/performance.json`、各次完整报告与 `final-scale.log`。

### 独立完整 Compose 与实际业务

在证据目录的 `compose-context`（独立完整仓库根）执行：

```powershell
docker compose --parallel 1 --env-file ../compose.env -f docker-compose.yml -f ../compose.override.yml -p rvport-kb-precision-1207 build --builder rvport-local-builder
docker compose --env-file ../compose.env -f docker-compose.yml -f ../compose.override.yml -p rvport-kb-precision-1207 up -d --wait --wait-timeout 240
```

全量构建及唯一一次 up 均退出 0；7 个默认服务均运行，6 个定义了健康检查的服务 healthy；Worker 无独立 Docker healthcheck，以注册及连续成功处理三次任务验证。专用 298xx 端口、网络、数据卷和随机凭据；没有挂载当前用户运行数据或 Docker socket，没有调用真实 SSH 或模型。后端镜像 SHA-256 为 `8142b8e97907b4b2154f9ee5ad4f5b7ed6f21b27e0bcd3156860920b12f7cf00`，运行中关键工具源码摘要与固定候选逐项相同。

验收客户端在专用网络的只读容器中运行 `compose_smoke.py`，通过真实 HTTP 验证：上传固定源码、扫描、默认/ALL/EXCLUDED/HINTS 四种视图、readiness、标准报告、批量人工处置、确认清单、再扫描及历史读取。**扫描候选、报告条目及确认清单均为 16**；排除的 cpuid 和条件守卫不进入报告，不要求用户在 KB 再做一次人工准入。原扫描记录在人工复核后不变，重新扫描后历史报告仍可读取。

证据包括 compose-build.log、compose-up.log、compose-health.jsonl、compose-images.txt、compose-tool-hashes.txt、runtime-identity-check.txt、compose-smoke.log、compose-business.json、compose-services.log。日志仅包含新数据库 Liquibase 初始化时查询尚不存在的锁表记录；随后迁移完成，无扫描或报告业务异常。

### 清理与边界

已导出报告并删除本轮临时测试/验收容器、专用卷、网络及五个镜像标签，没有全局 prune。Compose 网络因独立客户端曾连接，在删除客户端后单独清理。临时凭据文件已删除；固定源码、报告及独立 Git 索引作为忽略的本地验收资料保留。四份 remaining-*.txt 均为空；user-containers-before.txt/after.txt 对照显示已有用户容器 ID 和镜像不变。

当前修复及验证完成；后续可在用户授权后同步规范并归档。本轮没有更新当前用户测试环境，旧扫描记录不会自动变化。

## 2026-12-08 归档与提交前核验

已同步五份主规范并归档，87 项任务全部完成；`openspec validate --specs --strict --no-interactive` 通过全部 22 份规范。产品代码、测试驱动、依赖和规则与上述已验收树逐项相同，沿用其单元、覆盖率、规模和完整 Compose 证据，本轮未重复执行全量验收。

提交前 `git diff --cached --check` 发现精度夹具 CMakeLists.txt、src/vectorcalc.cpp 和 test_architecture_constraint_component.py 各有一行多余末尾空行，已仅删除这些空行，未改变源码位置及测试逻辑。调整后的暂存树为 `ddd816ebd8db72bcafd474f53edd7079a994dd03`（不含本段后补记录），以 `git -c core.autocrlf=false archive` 导出独立只读源码，在既有运行镜像 `rvport-backend:local` 的 scanner Python 环境中执行定向组件回归；没有操作现有运行容器。

容器使用独立名称 `rvport-kb-commit-check-1208`，无网络、只读根文件系统、2 CPU/2 GiB、独立 tmpfs，命令为 `/opt/kb-scanner-venv/bin/python -m unittest tests.test_architecture_constraint_component -v`。7 项测试全部通过，耗时 32.192 秒，包括固定夹具的 16 条候选逐项定位断言；退出后临时容器自动删除。相关命令的源码树和日志保存在忽略的 `tools/kb-scanner/.migration-reports/commit-1208/`。该组件回归只验证空行清理影响，不代替上述独立单元覆盖率。空白检查重新通过。
