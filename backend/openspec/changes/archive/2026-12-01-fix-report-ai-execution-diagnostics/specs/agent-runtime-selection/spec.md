## MODIFIED Requirements

### Requirement: Agent 输出必须保留合并输出
后端 SHALL 为所有 agent adapter 生成统一执行结果，分别有界保留 stdout 和 stderr，并生成携带流来源标签的 `mergedOutput`。合并顺序 SHALL 采用读取器观察到的全局片段顺序，不承诺两个独立 pipe 的实际物理写入顺序；超出限额 MUST 明确标注截断，不能称为完整原始输出。

#### Scenario: 记录 stdout stderr 顺序
- **WHEN** agent 进程同时产生 stdout 和 stderr
- **THEN** 后端 SHALL 分流保留输出，按观察序号合并保留片段，并保留流来源标签
- **AND** 未超限时 SHALL 保留完整文本，不重复头尾重叠内容；超限时保留头尾并说明缺失部分。

#### Scenario: agent 执行失败
- **WHEN** agent 进程退出码非 0、超时或被中断
- **THEN** 后端 SHALL 从执行事实及有界保留输出中提取可信安全信号，生成脱敏失败摘要；无法识别时明确 UNKNOWN
- **AND** 错误响应和任务事件 MUST NOT 泄漏 API key、授权头、完整 prompt、源码或服务器真实敏感路径。

#### Scenario: agent 输出保存
- **WHEN** 业务需要保存 agent 输出 artifact
- **THEN** 后端 SHALL 优先使用包含安全 `stdout`、`stderr`、`mergedOutput`、`exitCode`、`timedOut` 及截断元数据的结构化输出
- **AND** 保存前 SHALL 完成凭据和授权头脱敏及业务敏感内容过滤，不能先保存原始输出再过滤展示摘要；报告诊断不得额外保存原始输出制品。

#### Scenario: 正常输出不能挤掉后续错误
- **WHEN** stdout 超过保留限额后 stderr 出现错误或 stderr 自身持续增长
- **THEN** SHALL 各自保留最多 64 KiB 的 UTF-8 文本，默认头部 16 KiB、尾部 48 KiB，并持续排空管道
- **AND** SHALL 记录每流观察、保留、丢弃字节和截断/采集完成状态；合并文本最多 128 KiB、保留片段最多 4096，不能出现无界内存或阻塞进程。

### Requirement: Agent Runtime 输入输出必须保持 UTF-8 字符完整性
后端 SHALL 在统一 Agent Runtime 执行边界以 UTF-8 传递文本输入并解码文本输出，任何受支持 Agent Adapter MUST NOT 因平台默认编码或读取缓冲区边界损坏非 ASCII 内容。

#### Scenario: Codex 接收中文提示词
- **WHEN** 业务阶段通过 Codex Adapter 提交包含中文的 prompt
- **THEN** Adapter SHALL 通过 Codex 支持的非交互输入协议以 UTF-8 提交完整 prompt
- **AND** 完整 prompt MUST NOT 作为依赖平台默认原生编码的命令行参数传递。

#### Scenario: 其他 Agent 接收中文提示词
- **WHEN** 业务阶段通过 DeepSeek Harness、OpenCode 或后续受支持 Adapter 提交包含中文的 prompt
- **THEN** Adapter SHALL 优先通过该 CLI 支持的非交互 stdin 协议以 UTF-8 传递 prompt
- **AND** 固定 CLI 版本不支持 stdin 时，Adapter SHALL 仅在已验证的 UTF-8 原生编码环境中通过受控参数传递
- **AND** Agent 接收到的 Unicode 内容 SHALL 与业务阶段生成的内容一致。

#### Scenario: prompt 为空或仅包含 ASCII
- **WHEN** Agent 执行请求不包含 stdin 内容或 prompt 仅包含 ASCII
- **THEN** 统一进程执行器 SHALL 正确关闭 stdin 并保持非交互执行
- **AND** 现有 ASCII Agent 调用行为 SHALL NOT 因 UTF-8 支持而改变。

#### Scenario: 中文输出跨读取缓冲区边界
- **WHEN** Agent stdout 或 stderr 中的 UTF-8 多字节字符跨越底层读取缓冲区边界
- **THEN** 后端 SHALL 使用有状态 UTF-8 解码保留完整字符
- **AND** stdout、stderr 与 `mergedOutput` MUST NOT 因分块解码产生替换字符或问号。

#### Scenario: 达到 Agent 输出上限
- **WHEN** Agent 输出达到分流保留限额或尾部环形窗口移动
- **THEN** 后端 SHALL 在完整 UTF-8 字符边界选择保留片段，并标注缺失范围与截断
- **AND** 已保留 stdout、stderr、合并文本和脱敏摘要 SHALL 可解码；不能因保留限额停止排空进程管道。

#### Scenario: stdin 写入期间 Agent 提前退出
- **WHEN** Agent 在 UTF-8 prompt 写入完成前退出或关闭 stdin
- **THEN** 后端 SHALL 返回受控执行失败，分别保留输入写入失败事实、观察到的进程退出事实及已有安全输出
- **AND** 合成错误码 MUST NOT 冒充真实退出码，错误信息 MUST NOT 包含完整 prompt、API key 或授权头。

#### Scenario: Workspace 文本文件读写
- **WHEN** Agent 业务阶段生成输入 JSON、读取结果 JSON 或写入 Agent 文本配置
- **THEN** 后端 SHALL 显式使用 UTF-8 编码
- **AND** 文件读写 MUST NOT 依赖宿主机或容器的平台默认编码。

## ADDED Requirements

### Requirement: Agent 执行事实必须可安全关联且不伪造根因
统一执行边界 SHALL 提供独立于业务阶段的退出来源、启动/I/O/超时事实、采集元数据、耗时及清理状态，基于可信来源生成有界安全分类与双语摘要。未知字段 SHALL 为空或 UNKNOWN，不通过可执行文件名字硬编码已安装版本。

#### Scenario: 启动异常与退出分离
- **WHEN** 进程尚未启动即抛错，或 supervisor 返回启动失败标记
- **THEN** SHALL 分别表达未观察到退出和实际观察到 supervisor 退出，记录 exitCodeOrigin；不得伪造 DSH 本身退出码。

#### Scenario: 不可信文本不能影响重试
- **WHEN** 工具输出、源码、提示词或任意上游正文包含类似 401、429、HMR、沙箱错误的文本
- **THEN** SHALL 不仅凭 substring 判定根因或重试策略；只有受管组件事实或固定 CLI 已验证错误结构可产生明确分类，其余为 UNKNOWN。

#### Scenario: 诊断先安全化再持久化
- **WHEN** 输出含明文/跨块/裁切边界的凭据、Bearer、URL 参数、ANSI、源码、路径或超长文本
- **THEN** SHALL 在写入日志、数据库、SSE 或制品前生成白名单诊断，清洗后限长，不能持久化原始自由文本后再脱敏
- **AND** 摘要最多 2048 UTF-8 bytes、单诊断最多 16 KiB；无法安全处理时仅输出结构化事实和 UNKNOWN 模板。

#### Scenario: DSH 与代理路由区分
- **WHEN** 报告使用受管 DSH 或 CODEX CHAT
- **THEN** SHALL 分别记录 NATIVE_ADAPTER 或实际代理路由；DSH 故障不得标为 OpenCodex 代理故障，共享改动须保持各 Adapter 的执行和超时边界。

#### Scenario: DSH 只读安装依赖的缓存链接
- **WHEN** 固定 DSH 在 `.runtime/.dsh/profiles/node_modules` 创建指向镜像安装依赖树中同名包的链接，包括嵌套版本或缺省可选依赖
- **THEN** 报告资源守护及后续沙箱准备 SHALL 允许这些受限链接而不修改目标或授予写权限，链接本身计入工作区额度
- **AND** 指向安装依赖树之外、不同名称或位于 input/source/output 的链接 SHALL 仍被拒绝。

#### Scenario: 截断或歧义终态
- **WHEN** DSH stderr 被截断或含多个终态前缀，不能确认正文与终态边界
- **THEN** SHALL 保留退出及采集事实并使用 UNKNOWN，不根据疑似末行改变永久失败重试策略。
