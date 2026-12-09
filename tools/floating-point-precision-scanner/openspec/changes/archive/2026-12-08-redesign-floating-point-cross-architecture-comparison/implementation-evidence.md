# 实施记录

## 原始基线（2026-12-04）

工具独立根为 `tools/floating-point-precision-scanner`。实施前记录了工作区差异；backend 与 KBscanner 的其他修改不属于本变更。

私有报告位于仓库根 `.migration-reports/fp-cross-architecture-20261204/`，不提交。`baseline-head.txt`、`workspace-before.txt` 和 Git 原始 LF 字节导出的 `baseline-tool.tar` 固定基线来源。独立容器使用 4 CPU、4 GiB、无网络，不连接现有部署。

开发镜像 ID：`sha256:c33535cf8357173e572e84e1e52a3cdb69a1d75ca7fcb3f2daa5375b3520d759`。容器内从基线 tar 恢复源码并执行 `make verify-release`，退出码为 0。

- 旧版本单元/合同测试：474 项通过。
- Python 整体行覆盖率 97.75596072931276%，分支 94.72295514511873%；受影响模块原始门禁全部通过。
- C++ 整体行覆盖率 98.94894894894894%，分支 92.24806201550388%；两个自有模块分别达标。
- 旧可执行语料 validation 与旧 S/M/L benchmark 门禁通过。原始 JSON 保存在私有 `baseline-artifacts/`。

以上仅是旧版本基线；本次实现的交付验收记录见下文。

## 双端依赖与执行探针

双端验收镜像 ID 为 `sha256:16e1962171fd4eae0787c7586e192a753a3061dabf609db534fe44bfbfa1af62`，由上述开发镜像与 `Dockerfile.comparison` 构建。

| 依赖 | 固定版本 | 用途 |
|---|---|---|
| Clang/LLVM | 21.1.8 | 两端 AST、BC 与可执行程序编译 |
| RISC-V GCC 支持文件 | 13.3.0-6ubuntu2~24.04.1cross1 | 交叉链接所需 startup/libgcc |
| RISC-V libc/sysroot | 2.39-0ubuntu8cross1 | 固定 Linux LP64D 运行库 |
| QEMU user | 1:8.2.2+ds-0ubuntu1.20 | RISC-V 模拟执行，不代表真实 RV 硬件 |
| MPFR | 4.2.1-1build1.1 | 256-bit 高精度参考 |

完整实际安装清单、工具可执行文件摘要及发行包许可文本分别保存为私有 `packages.tsv`、`executables.sha256`、`dependency-licenses-full.txt`。这些依赖仅进入验收环境，不作为扫描证据附件触发执行。许可原文以安装包 copyright 文件为准，包含 QEMU/GCC 的 GPL 系列、libc/MPFR 的 LGPL 系列及随包其他组件许可。

固定 C 程序已用原生 x86 和 `qemu-riscv64` 执行，原始位型和二进制摘要已保存。数值 oracle 在运行前写入 `tests/fixtures/comparison/numerical-oracle.json`。`tests/integration/test_cross_numeric_samples.py` 重新编译两端与参考程序，独立核对 MPFR 输出等于精确有理数和，并验证六个退化输入、六个目标改善输入及六个共同缺陷输入。探针之后已接入实际 Scanner 完整合同、身份、域与可信附件校验链路，详见交付验收结果。

## 交付快照与隔离环境

基线 commit 为 `062b7e663657880987b6ec36f1e3eee1dc90b718`。采用只读 `git archive HEAD` 导出根目录基线，再只覆盖本工具的 325 个跟踪/未跟踪文件，未纳入 backend 或 KBscanner 的其他工作区修改。逐文件使用 `git hash-object --stdin-paths` 校验 Git 规范化字节；宿主 CRLF 转换后的内容必须与 Git blob hash 一致。没有修改真实 Git index、创建提交或推送。

临时 index 构树方式曾被自动审批禁止，故没有声称存在拟交付 Git tree。可审计的替代来源为基线 commit、`candidate-root.tar`、逐文件 Git blob/SHA-256 清单 `candidate-byte-manifest.json` 和源码快照目录。清单 SHA-256 为 `90a75dcdcb639089c420998024e41fc2cf9fb40faabff4e253305c4ea45a1e80`；验收后补写的任务勾选和本记录属于文档收尾，不用于替换已测源码。

最终工具镜像 `rvport-fp-cross-final2:20261204` 的 ID 为 `sha256:15b54a253fc481717879385c8141d7cec37d116d26bc95f7e68c6be859833781`。构建容器 4 CPU / 4 GiB / network none，使用已固定依赖镜像，清空其中的旧 `/workspace` 后从快照重新安装工具、生成全部 BC 夹具，并以 `cmake --build build --parallel 2` 重新编译 C++。成功退出后冻结为上述镜像；没有用旧 worker 或旧测试报告代替当前源码。完整命令与构建输出保存在 `final-source-build.log` 及本次工具调用记录。

实际完整工具验收命令（仓库根 PowerShell）：

```powershell
docker run --name rvport-fp-final2-accept-20261204 --cpus 4 --memory 4g --network none -e CMAKE_BUILD_PARALLEL_LEVEL=2 rvport-fp-cross-final2:20261204 make verify-comparison
```

标准可重建的 Dockerfile 流程见工具 README。原始日志为 `final2-accept.log`；Makefile 为 unit、integration、numeric 分别写入独立 JUnit，避免覆盖。首次完整运行的 `final-accept.log` 保留数值报告汇总 KeyError：三条参考汇总与 18 条 Scanner 样本混放，已分开为 cases/pipelineCases 并通过定向回归，随后重跑完整入口。修复只涉及验收报告与 Makefile，生产可执行源码和 Compose 安装包字节不变。

## 已核对的单元测试与覆盖率

lint、mypy（67 个源码文件）通过；Python unit/contract 共 704 项通过，失败、错误、跳过均为 0。
Python 整体行覆盖率 **98.18470215015861%**、分支 **95.7983193277311%**。Makefile 对整体及 40 个受影响/复用模块逐个执行 >=90% 门禁，全部通过，CLI 分支恰为 90%，没有降低门槛。

统计以 `pyproject.toml` 的整个 `src/floating_point_precision_scanner` 为 source，包含未加载模块，omit 为空；唯一显式 exclude_also 为 `if TYPE_CHECKING:` 下仅供静态类型检查的导入，运行时不执行。测试、第三方依赖和生成 CMake/LLVM 产物不属于自有运行代码。C++ 纳入全部两个自有可执行源文件。没有排除难测业务分支，源码没有新增 pragma: no cover。

| C++ 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| 整体 | 98.970588% | 92.592593% |
| ir_facts.cpp | 99.189627% | 92.460317% |
| ir_worker.cpp | 96.825397% | 94.444444% |

报告：私有 `final-artifacts/coverage/coverage.json`、`coverage.xml`、`htmlcov/`、`cpp-coverage.json` 以及 `final-artifacts/unit-tests.xml`。逐模块数字见本记录末尾的覆盖率表。

## 根目录 Compose 与实际安装包

从仓库根调用隔离快照的 Compose；构建使用 `rvport-local-builder`（2 CPU / 8 GiB），`--parallel 1` 顺序构建 frontend、minio、backend，C++ 编译并发为 2。全部默认服务构建通过，镜像为 `rvport-fp-accept-{frontend,minio,backend}:20261204`。backend ID：`sha256:86e7ade93a381683aea24ba6245156c50b60f8c20e82f162fc08016635eb7ed4`。

运行时使用独立项目 `fp-cross-accept-20261204`、internal 网络和命名卷，未发布宿主端口；移除了 Docker socket 和真实工作目录挂载。只有本地固定测试凭据，未读取真实 `.env`。一次 `up -d --wait --wait-timeout 180` 成功：六个有健康检查的服务 healthy，worker running（原配置没有 worker healthcheck）。

```powershell
docker compose --parallel 1 --project-directory D:/projects/RvPort/.migration-reports/fp-cross-architecture-20261204/candidate-root --env-file .migration-reports/fp-cross-architecture-20261204/isolated.env -f .migration-reports/fp-cross-architecture-20261204/candidate-root/docker-compose.yml -f .migration-reports/fp-cross-architecture-20261204/isolated-compose.yml -p fp-cross-accept-20261204 build
docker compose --project-directory D:/projects/RvPort/.migration-reports/fp-cross-architecture-20261204/candidate-root --env-file .migration-reports/fp-cross-architecture-20261204/isolated.env -f .migration-reports/fp-cross-architecture-20261204/candidate-root/docker-compose.yml -f .migration-reports/fp-cross-architecture-20261204/isolated-compose.yml -p fp-cross-accept-20261204 up -d --wait --wait-timeout 180
docker exec fp-cross-accept-20261204-backend-1 /opt/specialized-analysis-venv/bin/python /tmp/installed-contract.py
```

实际安装的 `fp-precision-scanner` CLI 用真实双端 Clang 跑完五类合同：完整请求与重试均 complete、两个独立 ABI 比较 Finding、语义摘要相同；缺失目标与单端工具链错误均 partial、无 Finding、保留 source 分母，退出码 4；旧请求 complete 且标记 legacy_migration。工具版本 0.7.0.0，schema 2.0 能力可协商。

前端首页与 backend `/actuator/health` 正常。日志中空数据库首次检查 changelog lock 表出现一次表不存在，随后 129 条 Liquibase change set 全部成功且释放锁；未发现持续启动故障。记录位于 `compose-build.log`、`compose-up.log`、`compose-health.json`、`compose-logs.txt`、`backend-health.txt`、`frontend-index.html`、`installed-contract-results/`。验收后停止了独立测试项目，原有服务继续运行。

此项验证工具安装与交接合同，不表示产品后端已切换双端输入。实际双端制品编排、持久化、报告准入与上线仍由后端独立 change 完成；本次没有修改后端或前端实现。

安装包额外执行逐文件校验：71 个 Python/schema/profile 文件的 SHA-256 与拟交付源码完全一致，见私有 `installed-byte-verification.json`。同一安装镜像补测显式启用旧 long-double-abi 规则，complete 且保留两个旧模式 Finding，见 `installed-final-results/`。

同一安装镜像还真实生成两端 build-faithful BC，并通过已安装的 `fp-ir-worker` 比较 FMA contraction：complete、一个独立 semantic_difference Finding，未声称精度退化。完整六场景结果见 `installed-ir-results/`，本次没有用测试目录中的 worker 替代实际安装的 worker。

## 旧模式差异审校

旧 206 条语料保留原 oracle 和全部分母，strict precision/recall 均为 100%，质量门禁通过。当前 exact 为 205/206（99.514563%，门槛 95%），没有用 observed 回填旧预期。

唯一差异是 `long-double-abi-typedef`：旧版本将 Clang `BuiltinType` 等纯类型结构节点误记为 unsupported_floating_fact，导致 scan.status=partial；本次 canonical 类型摄取将其识别为结构节点后为 complete。实际 Finding ID、位置、affectedCount、ABI difference assessment 及其证据引用均与基线一致，没有新增/丢失风险。已逐字段对照基线与当前 JSON（私有 `typedef-current.json`），该差异是无效缺口消除，非精度规则阈值变化。旧 oracle 仍冻结为 partial，所以准确保留上述非 exact 计数；错误/预算/抑制生命周期门禁保持 100%。

## Python 受影响模块覆盖率

| 模块 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| __init__ | 100% | 100% |
| application | 94.03% | 91.35% |
| ast_relations | 100% | 100% |
| benchmark | 100% | 97.92% |
| benchmark_runner | 100% | 96.43% |
| budget | 100% | 95.45% |
| build_contexts | 97.37% | 91.67% |
| cache | 98.23% | 100% |
| candidates | 100% | 100% |
| canonical_types | 100% | 100% |
| cli | 98.18% | 90% |
| comparison_application | 100% | 100% |
| comparison_benchmark | 98.91% | 93.75% |
| comparison_corpus_runner | 98.57% | 96.43% |
| comparison_entities | 100% | 98.15% |
| comparison_inputs | 100% | 100% |
| comparison_intrinsics | 100% | 100% |
| comparison_pairing | 99.09% | 98.57% |
| comparison_protocol | 97.66% | 94.74% |
| comparison_registry | 100% | 100% |
| comparison_result | 100% | 100% |
| comparison_selection | 100% | 100% |
| comparison_semantics | 99.17% | 97.73% |
| comparison_suppression | 100% | 100% |
| compilation | 94.38% | 92.16% |
| corpus_runner | 98.37% | 95% |
| evidence | 100% | 98.48% |
| facts | 95.88% | 91.4% |
| frontend | 98.65% | 94.44% |
| ir_worker | 100% | 97.22% |
| numerical_accuracy | 98.74% | 97.78% |
| profiles | 98.89% | 91.67% |
| protocol | 99.25% | 95.45% |
| reduction_candidates | 100% | 100% |
| result_v2 | 98.17% | 94.32% |
| rules | 97.36% | 93.95% |
| source_locations | 100% | 100% |
| step_descriptions | 100% | 100% |
| suppression | 100% | 100% |
| validation | 99.37% | 98.08% |

## 最终完整门禁结果

`rvport-fp-final2-accept-20261204` 的 `make verify-comparison` 已完成，容器退出码 **0**。
Python unit/contract **704/704**、真实 integration **52/52**、C++ CTest **23/23** 全部通过，无跳过；comparison-validation 另重新执行数值集成测试 **1/1**。

新模式保留九条静态规则各六正、六负、三个 unknown（135 条），加精度规则六退化、六改善、六共同缺陷及三个 unknown（21 条），合计 **156/156 exact**。
全部十规则 strict/supported precision 和 recall 均为 100%，每个正例都真实执行两端 Clang 摄取/扫描；精度正反例还执行固定 x86/QEMU-RISC-V 程序和 MPFR 参考，使用原始位型重新计算误差。未知场景保留分母，不转成安全负例。

`lifecycle-matrix.json` 中 20 项生命周期要求解析到 **48 个实际参数化测试用例**，JUnit 中全部成功，lifecycle exact=100%。私有汇总脚本校验每个测试入口实际存在且没有 failure/error/skipped，缺报告不会产生成功结论。

| 规则 | TP | FP | FN | strict precision | strict recall | exact | abstention |
|---|---:|---:|---:|---:|---:|---:|---:|
| floating-environment | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| fma-contraction | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| fragile-fp-comparison | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| long-double-abi | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| math-library-variance | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| mixed-precision-conversion | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| reduction-reassociation | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| unsafe-fp-optimization | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| x87-excess-precision | 6 | 0 | 0 | 100% | 100% | 100% | 20% |
| numerical-accuracy-regression | 6 | 0 | 0 | 100% | 100% | 100% | 14.29% |

supported precision/recall 与 strict 相同；abstention 为预先要求的 unknown 用例占比。long-double-abi 的六个纯 float/double 负例无 long double 候选，单独报告 not_applicable=6，仍保留语料分母。

旧 S/M/L 全部门禁通过。新双端性能在 4 CPU / 4 GiB / network none 下运行，每档三次冷、三次热及一次搬迁：

| 档位/计算对 | 冷 wall 中位数 | 热 wall 中位数 | 冷 CPU 中位数 | 热/冷 | RSS |
|---|---:|---:|---:|---:|---:|
| S / 20 | 0.554748 s | 0.150710 s | 0.547883 s | 27.17% | 89,440,256 B |
| M / 100 | 1.890041 s | 0.249939 s | 1.873927 s | 13.22% | 90,759,168 B |
| L / 500 | 7.718740 s | 0.756318 s | 7.686055 s | 9.80% | 90,759,168 B |

每档七次语义摘要一致，wall/CPU 不超过原绝对限额两倍、RSS <=4 GiB、热/冷 <=60% 全部通过。500+500 高歧义候选仅使用 1,000 条匹配边，保留 1,000 个 ambiguous assessment，无笛卡尔积。初次双端基线不自动覆盖旧基线；未来输入相同且提供已审定双端 baseline 时执行 20% 回退门禁。

最终原始产物统一位于私有 `.migration-reports/fp-cross-architecture-20261204/final-artifacts/`：`validation/` 保存旧当前 observed、冻结 oracle 摘要和逐规则结果；`comparison-validation/` 保存静态当前 observed、oracle 摘要、逐例扫描与数值完整链路报告；`benchmark/` 和 `comparison-benchmark/` 保存性能观测；`coverage/` 保存 Python/C++ 覆盖率；各阶段独立 JUnit 位于相应目录。汇总为 `acceptance-summary.json`，来源与资源元数据为 `delivery-provenance.json`。这些私有报告不提交。

OpenSpec strict 校验通过；相关 15 份文档的 22 个本地文件链接校验通过。实施与验收完成，下一阶段为用户授权后的规范同步和归档；本次没有自动同步、归档、提交或推送。
