## 1. 固定范围与复现证据

- [x] 1.1 确认 dev、backend 独立根和现有用户变更，登记实施基线、受影响 Java/Python 模块及独立资源命名；不操作当前用户部署。
- [x] 1.2 在 backend 内固定最小 AVX2 和普通 C/C++ 源码夹具，保留 GCC 原始编译参数，建立 Clang 默认成功与旧自动私有头注入失败的真实 Docker 对照。
- [x] 1.3 固定 contracts.md 的 H01–H14 测试映射，记录 Clang 21.1.8、GCC 12/13 及 openEuler 本地镜像可用性；未覆盖发行版明确披露。

## 2. 受管资源头校验

- [x] 2.1 实现实际 Clang resource 探测与有界进程处理，验证目录、真实边界、通用和 x86 intrinsic 必需头；补齐缺失、超时、非零和畸形输出单元。
- [x] 2.2 将资源完整性加入工具链缓存命中和原子部署后复验，沿用锁、SHA 与清理规则；覆盖有效标记但头损坏、越界及重新部署仍失败。
- [x] 2.3 用独立容器搬迁受管 bundle，验证动态资源位置及真实预处理/编译；确认现有打包保留配套头，不更换锁定工具链版本。

## 3. 逐 TU 头搜索计划

- [x] 3.1 从展开后的原命令解析保序搜索上下文，支持语言、target/ABI、sysroot、标准库、toolchain、resource-dir、相对目录及分离/等号参数形式。
- [x] 3.2 区分原编译器隐式私有头、标准库、系统头及项目显式目录，依据编译器探测和安装边界分类；补齐多布局及误判反例。
- [x] 3.3 调整自动补充策略，避免 GCC intrinsic 抢占 Clang resource，保留必要标准库/系统目录；真实验证 AVX2 选中头来源和 LLVM 可读 BC。
- [x] 3.4 保留项目显式 I/iquote/isystem/idirafter 次序、包装头及宏语义，确证私有头或资源覆盖冲突时明确拒绝，不静默删除或重排。
- [x] 3.5 正确处理 nostdinc/nostdinc++/nobuiltininc、显式 resource 和标准库选择，补充可满足与不可满足输入的正常/失败单元和真实回归。
- [x] 3.6 建立含有效搜索上下文、编译器/resource 身份与环境指纹的进程内缓存；验证双 sysroot、相对目录隔离及相同上下文探测次数。
- [x] 3.7 保留原路径/response-file/不支持参数/取消/预算规则及其他 TU 继续执行，原实施未引入 CMake 筛选；后续用户授权的范围见第 8 节。

## 4. 身份、诊断与历史兼容

- [x] 4.1 将 clang-resource-v1 和保序搜索语义摘要纳入新规范化输入，规范化部署根；验证顺序变化改变身份，移动等价目录身份稳定，不修改现有 canonical 算法。
- [x] 4.2 对接可选安全 summary 策略标记和既有 schema/profile 消费者，补齐 Java/Python 协议回归、旧标记缺失、同 run 幂等及新 run 生成；禁止回写历史制品。
- [x] 4.3 实现资源探测、资源无效、搜索探测和显式冲突的稳定原因与双语恢复说明，保持未知编译错误原分类。
- [x] 4.4 在落盘和返回前执行有界诊断脱敏，覆盖秘密宏、环境、私有目录、超长多行输出和截断；保留有效起因，不保存完整命令。
- [x] 4.5 维护 Java 服务/异常映射单元，验证主构建成功与 BC 失败分离、逐项失败保留及混合 PARTIAL，不将头修复等同全量成功。

## 5. 完整单元与覆盖率

- [x] 5.1 按最终候选源码构建 Docker unit-test 镜像，默认独立执行完整 mvn clean verify；限制 2 CPU/6 GiB、MAVEN_OPTS=-Xmx1536m，记录实际 tree 与镜像。
- [x] 5.2 在独立容器执行后端完整自有 Python 单元与 branch coverage，覆盖 producer/resource/search/cache/diagnostic 全部正常、边界、异常；真实编译结果不替代单元断言。
- [x] 5.3 验证 Java 整体及受影响包、Python 整体及 producer/新增模块的行和分支均至少 90%，包含未加载自有源码；沿用有理由的生成/第三方排除，不降低门槛。
- [x] 5.4 验证 JaCoCo exec/XML、Python 报告和采集凭据缺失门禁，导出当前单元结果、覆盖率范围及报告；不足或受阻保持任务未完成。

## 6. 真实编译与独立 Compose

- [x] 6.1 在固定 Clang 与 GCC 12/13 独立镜像跑 H01–H07 的关键真实编译，验证 intrinsic 归属、普通 C/C++ 标准库、搜索控制和正确 LLVM 输出；记录发行版证据边界。
- [x] 6.2 构造混合记录与原 CMake 越界反例，验证目标 AVX2 TU 恢复但其他真实失败与计划记录不消失，不要求此场景 READY。
- [x] 6.3 在 backend 私有验收目录准备 Compose override、专用账号/卷/网络/端口和本地 SSH 构建夹具，限制资源并确认不引用用户数据库、真实 SSH 或模型。
- [x] 6.4 从仓库根完整构建默认 Compose 服务，再一次 docker compose up -d --wait；记录健康状态和日志，不用仅启动 backend 代替整体验收。
- [x] 6.5 通过本地 SSH 夹具执行真实 GCC 主构建、BC 后处理、bundle 回收校验、存储、授权查询与下载；分别验证正常成功和资源/显式冲突失败。
- [x] 6.6 验证工具链缓存失效/恢复、manifest 身份、新 run 策略及旧制品下载字节不变，检查错误脱敏、PARTIAL 和其他 TU 继续执行。

## 7. 交付与清理

- [x] 7.1 更新后端对接/运行说明，记录实际改动、矩阵结果、命令、报告、覆盖率、已知残留及未复验环境；不把 CMake 问题或旧报告宣称已修复。
- [x] 7.2 执行 OpenSpec 严格校验及最终范围检查，仅后端改动，保留用户已有文件；所有实现与验收通过后再勾选完成。
- [x] 7.3 清理本次临时测试容器、网络、数据卷与无用镜像，保存清理证据，不执行全局 prune、不删除用户运行资源。

## 验收入口说明

从仓库根执行 `docker build --target unit-test -t rvport-bitcode-header-unit:local -f backend/Dockerfile .`，使用独立测试容器的默认入口运行完整 Maven 验证。Python 入口沿用 backend 的 `src/test/fixtures/README.md`：在容器 `/workspace/backend` 设置对应 PYTHONPATH，使用 `python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python`，导出 JSON 并运行现有 `coverage_gate.py start/verify` 流程。使用 start 时须先记录采集起点，再运行测试，不能补造凭据。

Compose 从仓库根使用实际生成的本轮专用 env/override 和 project 名执行完整 `build`，然后一次 `up -d --wait`。实施时将完整实际命令、退出结果与清理命令写入验收记录，不能用模板命令冒充已执行；独立构建与测试按模块顺序进行。

## 8. 用户补充授权：CMake 编译器探测筛选

- [x] 8.1 更新设计/规格/契约，仅排除经元数据与标准目录证实的 C/C++ CompilerId/CompilerABI，不扩大路径信任或修改历史制品。
- [x] 8.2 实现计划前筛选和有界双语排除日志，保留未知及项目同名文件、真实失败、零计划和预算语义。
- [x] 8.3 补充正常、边界和异常单元；真实 GCC12/13 + CMake/Bear C/C++ 构建证明业务 BC 全部生成。
- [x] 8.4 对最终源码重跑 Docker Java/Python 单元及整体/受影响模块至少 90% 行和分支覆盖率，导出新报告。
- [x] 8.5 完整独立 Compose 构建、一次 up -d --wait 和本地 SSH 构建/制品读取验收，保留新旧边界证据。
- [x] 8.6 更新验收记录和文档、严格校验、清理本轮临时资源；不自动更新用户部署。