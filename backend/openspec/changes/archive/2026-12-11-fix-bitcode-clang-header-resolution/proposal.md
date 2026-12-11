## Why

共享 bitcode 生产器把原 GCC 的隐式搜索目录全部作为 `-isystem` 传给 Clang，导致 AVX2 源码加载 GCC 私有 intrinsic 头并出现 builtin 未定义或签名不匹配。已有真实失败 manifest 和独立本地最小复现实验支持此原因，需要修正编译器头的选择，同时保留项目及标准库编译语义。

## What Changes

- 校验受管 Clang 的 resource directory、配套头文件与部署缓存，使用动态探测而非写死系统版本路径。
- 区分原编译器自动发现的私有头、C++ 标准库头及系统头，避免自动补充目录遮蔽 Clang 内部头；保留项目显式 include、宏、语言、target、ABI、sysroot 和 response-file 语义。
- 尊重 `-nostdinc`、`-nostdinc++`、`-nobuiltininc` 及显式 resource/toolchain 选择；不能安全重放时给出具体诊断，不通过删参数或换标准库伪造成功。
- 补充有界、脱敏、双语的头文件解析失败诊断，将策略及有效搜索语义纳入新制品身份，避免跨上下文缓存污染；既有 artifact-set 和历史构建结果不回写。
- 增加真实 Clang AVX2、C/C++ 标准库及特殊搜索参数回归，覆盖工具链缺失、探测失败、目录冲突和其他 TU 继续生成。
- 完成 Docker 独立单元、Java 与后端自有 Python 的整体/受影响模块行和分支至少 90% 门禁，以及完整独立本地 Compose 验收，结束后清理临时资源。

按 2026-12-10 用户补充要求，本轮增加已证实的 CMake C/C++ CompilerId、CompilerABI 探测记录筛选：从项目 TU 计划中排除并记录双语原因。只影响新生成计划，不升级编译器、不修改业务源码、不忽略 GCC 专属参数，不掩盖项目真实失败，也不改写历史制品。

## Capabilities

### New Capabilities

无新增独立能力。

### Modified Capabilities

- `shared-llvm-bitcode-artifacts`：补充 Clang 配套头校验、上下文相关的隐式头目录解析、显式选项保护、诊断与身份规则及真实编译回归要求。

## Impact

- 后端主要涉及 `src/main/resources/bitcode/produce_bitcode.py`、`RemoteBitcodeToolchainManager`、`BitcodeArtifactService` 及必要的错误码、元数据和相应 Java/Python 测试；只有证据显示打包缺陷时才调整后端工具链打包校验，不更换锁定来源或降低 SHA 校验。
- 沿用既有构建 bitcode 摘要、manifest、下载和任务日志接口，不新增 API 或要求前端改动；双语诊断复用现有字段，协议与消费者兼容性必须验证。
- 验收在独立本地 Compose 和专用模拟 SSH 构建节点中完成；不连接真实 SSH、模型或现有部署数据库，不改变当前用户测试环境。
- 保持 `dev`。规划及后续实现仅限 backend；前端、工具源码、仓库根、远程环境及用户已有工作区变更均不在修改范围内。
