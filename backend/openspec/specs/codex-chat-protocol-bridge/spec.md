## Purpose

定义后端受管 Codex Responses 与 Chat Completions 协议转换的语义、能力边界、鉴权隔离、执行生命周期和本地验证要求。

## Requirements

### Requirement: CHAT 桥接必须是受控的 Responses 协议转换
后端 SHALL 为 Codex + CHAT profile 使用固定版本 OpenCodex 完成实际 Responses → Chat Completions 转换；项目 SHALL 仅维护集成、准入、生命周期和诊断，不保留自有协议转换器作为生产路径或静默 fallback；同一受管 Adapter 路径 SHALL 服务 probe、KB_AI_EXTENSION 和 TEST_LOG_COMPARE。

#### Scenario: 创建桥接执行
- **WHEN** 已通过配置和权限检查的 Codex 调用使用 CHAT profile
- **THEN** SHALL 仅在现有 worker 运行角色内创建本次执行专属 OpenCodex 前台子进程和 loopback 监听，使用不可变 profile 快照及临时准入 token
- **AND** 上游 SHALL 固定为该 profile 的 CHAT endpoint、模型和凭据
- **AND** MUST NOT 新增 Compose 常驻代理服务、外部数据库、公网入口或主机暴露端口
- **AND** backend API 角色 MUST NOT 直接启动代理，管理探针 SHALL 通过内部 worker 分派执行

#### Scenario: Codex 配置桥接
- **WHEN** Adapter 生成 Codex 命令与环境
- **THEN** CLI SHALL 使用 Responses 协议及本次受控本地 URL/token
- **AND** CHAT 路径真实上游 API key SHALL 仅由 worker 和本次受管 OpenCodex 使用；允许写入代理专属 0700 目录内的 0600 临时配置，MUST NOT 进入 Codex 命令、环境或工作区
- **AND** MUST NOT 将仅转发 Responses 的代理认定为已经实现 CHAT 转换
- **AND** 项目准入层 MUST NOT 实现角色、工具、消息体或 SSE 的协议转换

#### Scenario: 第三方启动或兼容性失败
- **WHEN** OpenCodex 无法启动或无法完成所需文本/工具协议契约
- **THEN** SHALL 返回明确失败并保留未完成验收状态
- **AND** MUST NOT 自动切回自有转换器、其他模型、其他 provider 或原生 Responses

### Requirement: 桥接必须保留文本与工具的多轮语义
桥接 SHALL 正确映射当前受控工作流所需的文本、消息角色顺序、工具定义、调用及结果，保留跨轮的调用关联；MUST NOT 通过丢字段或拼接单条文本伪造兼容。

#### Scenario: 普通多轮文本
- **WHEN** Responses 请求包含 instructions、角色消息和多轮文本 input
- **THEN** SHALL 转换为等价的 CHAT messages，保持上下文和角色优先关系
- **AND** SHALL 将上游响应重建为合法 Responses 消息与完成状态

#### Scenario: 函数工具闭环
- **WHEN** Codex 提供函数 schema，上游返回一个或多个工具调用，随后 Codex 发送工具结果
- **THEN** SHALL 保留工具名称、参数、调用 ID、角色及各自结果对应关系
- **AND** SHALL 支持后续轮次请求并得到最终回答，不能串用并行工具的参数或输出

#### Scenario: Codex 自定义工具
- **WHEN** 固定 Codex 版本在当前工作流发出 custom/freeform 工具
- **THEN** SHALL 按已验证的显式映射转换定义、调用和结果，并恢复 Codex 期望的类型
- **AND** 无法等价支持的工具格式或约束 SHALL 返回明确不支持错误，不能静默当作普通文本
- **AND** 当前 probe 和两个受控阶段不能完成时 SHALL 保持整体兼容验收未完成

#### Scenario: 缺失或错误工具关联
- **WHEN** 输入工具结果缺少调用引用、关联不存在、重复冲突或参数格式错误
- **THEN** SHALL 返回受控协议错误
- **AND** MUST NOT 猜测对应调用或把该结果合并到其他任务上下文

### Requirement: 桥接必须实现可验证的流式事件和终态
桥接 SHALL 将 CHAT 流式响应转换为目标 Codex 支持的 Responses SSE 事件，并正确表达文本、工具参数、用量及成功/失败/不完整终态；MUST NOT 以连接结束代替成功完成。

#### Scenario: 文本与多工具流式增量
- **WHEN** 上游返回跨字节 UTF-8、跨 JSON 分块文本和交错工具参数增量
- **THEN** SHALL 保持事件顺序、item/content index、ID 与 delta 的一致关系
- **AND** SHALL 输出合法的创建、增量、完成事件，使 Codex 重建完整文本及每个工具参数
- **AND** 缓冲 SHALL 有界，不因长流耗尽内存

#### Scenario: 正常完成与截断
- **WHEN** 上游报告正常结束、长度截断或其他非成功 finish reason
- **THEN** SHALL 映射到对应 Responses 终态
- **AND** SHALL 仅在上游提供真实用量时返回对应 usage，不能伪造统计或将截断判为成功

#### Scenario: 流在完成前断开
- **WHEN** 上游 SSE 畸形、缺少终止事件、超时或中断
- **THEN** SHALL 返回受控失败；已发送流式头时 SHALL 发出可识别失败事件并关闭流
- **AND** MUST NOT 补造 completed 或让 probe 将部分 JSON 判定成功

#### Scenario: 非流式响应
- **WHEN** 支持范围内的请求选择非流式
- **THEN** SHALL 完整映射消息、工具调用、终态与上游错误，和流式路径保持同等业务语义

### Requirement: 桥接必须明确能力边界与上游错误
桥接 SHALL 维护与固定 Codex/OpenCodex 版本一致的受支持请求矩阵，使用完整输入的无状态文本/工具路径；经过验证的 CHAT reasoning 回传 SHALL 属于该矩阵，无法等价转换的能力 SHALL 明确拒绝。

#### Scenario: 非支持功能
- **WHEN** 请求依赖未实现的 previous_response_id、原生不透明加密 reasoning、未知 reasoning envelope、远端 compaction、后台任务、WebSocket、多模态或托管工具能力
- **THEN** SHALL 通过受支持 CLI 配置避免不必要请求，仍到达的请求 SHALL 返回明确能力不支持错误
- **AND** MUST NOT 静默忽略影响语义的字段
- **AND** 当前阶段工作流若实际依赖该能力 SHALL 更新设计并完成实现后才能通过验收

#### Scenario: 上游错误分类
- **WHEN** CHAT 上游返回 401/403、429、5xx、无效 JSON 或不可连接
- **THEN** SHALL 保留可识别的鉴权、限流、上游、协议或连接错误类别及安全摘要
- **AND** MUST NOT 将所有故障转换为普通空文本或通用超时

#### Scenario: 不自动降级协议
- **WHEN** 桥接上游出现错误
- **THEN** SHALL 遵守当前 profile 与剩余预算
- **AND** MUST NOT 自动切换到其他上游、模型、密钥或 Responses 原生协议

#### Scenario: 固定 Codex 的可选密文输出投影
- **WHEN** Codex 0.165.0 请求 include reasoning.encrypted_content，固定 OpenCodex 2.94.0 按实际上游结果产生受支持的 reasoning item
- **THEN** 桥接 SHALL 允许该输出投影及对应合法历史回传，由 OpenCodex 处理协议语义
- **AND** 项目 MUST NOT 假定 reasoning effort=none 必然无 reasoning，MUST NOT 自行伪造、删去或改写 reasoning item
- **AND** 原生不透明密文及未验证 envelope SHALL 仍明确拒绝

### Requirement: 桥接必须隔离请求并服从执行生命周期
桥接 SHALL 对每次执行隔离 token、profile、配置目录、上下文和取消句柄，并在成功、失败、超时或取消后释放全部资源；项目集成的安全边界 SHALL 不弱于已有 profile 与 Agent Adapter。

#### Scenario: 认证与任意目标防护
- **WHEN** 请求缺少/误用/过期临时 token，或试图提交任意目标 URL、覆盖模型/授权头、访问管理或其他不支持路径
- **THEN** SHALL 在发起上游请求前拒绝
- **AND** MUST NOT 携带上游凭据跟随跨源重定向
- **AND** 即使第三方会把未知模型路由到默认 provider，项目 SHALL 拒绝与执行快照不精确匹配的模型请求

#### Scenario: 并发不同 profile
- **WHEN** 两个 Agent 执行同时使用不同模型 profile
- **THEN** 请求、密钥、工具结果、目录和上下文 SHALL 严格隔离
- **AND** 一次执行的取消 MUST NOT 终止另一执行或复用其 token
- **AND** 业务任务和 probe SHALL 共同遵守 worker 的代理执行并发上限，排队 SHALL 消耗同一截止预算

#### Scenario: 执行结束
- **WHEN** Codex 正常结束、启动失败、超时、被取消或调用方取消执行
- **THEN** SHALL 停止接受新请求、终止上游调用、关闭监听与流，清理全部所属 Node/Bun/Codex 后代、临时配置、日志及状态
- **AND** 结束后的 token SHALL 失效，不能留下后台模型调用
- **AND** SIGTERM 后仍存活的进程 SHALL 在有限宽限后强制回收；发送信号本身 MUST NOT 视为已完成清理
- **AND** worker 重启 SHALL 安全回收自身遗留执行资源，不影响其他 worker 的活跃资源

#### Scenario: 日志和公共响应
- **WHEN** 产生转换诊断或返回 API 错误
- **THEN** SHALL 只暴露有界脱敏摘要、稳定原因码及必要安全元数据
- **AND** MUST NOT 记录完整 prompt、源码正文、工具输出、真实 API key、代理 token 或内部敏感路径
- **AND** 第三方默认日志、配置备份和状态文件 SHALL 被关闭或限制在执行专属临时区并按生命周期销毁，不得成为持久秘密副本

### Requirement: 桥接必须由本地单元测试和真实 CLI 验证共同验收
项目自有集成 SHALL 具备独立单元测试，第三方转换 SHALL 通过固定版本真实 Codex 的本地 Docker 协议验证；单纯 HTTP 成功、静态 fixture 自洽或上一轮自研转换报告 MUST NOT 作为新实现兼容的充分证据。

#### Scenario: 模块单元测试
- **WHEN** 验证替换后的转换集成
- **THEN** SHALL 对自有路由/配置/准入/就绪检查、预算、并发/取消、进程回收、诊断、锁校验及探针分派分别提供正常、边界与异常单元测试
- **AND** 未加载自有源码 SHALL 纳入整体及完整受影响模块行/分支各至少 90% 门槛
- **AND** 第三方原始源码和自动生成代码的排除 SHALL 明列理由，自有胶水代码或补丁 MUST NOT 借第三方名义排除

#### Scenario: 真实 CLI 与本地模拟上游
- **WHEN** 固定 Codex 连接本地模拟 Responses 与 CHAT 上游
- **THEN** 原生和 OpenCodex 两条路径 SHALL 分别完成三项 probe、函数工具与 custom apply_patch 的实际执行/回传及多轮交互
- **AND** SHALL 验证文本和多工具 SSE 分块、UTF-8、截断/用量、错误关联、不支持能力、畸形/断开/无终态流、鉴权/限流/上游错误、配置回退、未知模型、并发、超时和取消
- **AND** SHALL 按现有文本/工具/流式/能力边界要求判定结果，MUST NOT 因采用第三方而放宽协议验收
- **AND** SHALL 分别记录单元测试、CLI 模拟集成和完整 Compose 验收，不连接或修改远程 dev/test，不宣称未执行的真实模型测试

### Requirement: OpenCodex 启动必须验证实际配置且不得采用隐式默认值
worker SHALL 在启动前严格验证生成配置，在启动后确认本次实例的有效 provider、上游、模型、端口及监听范围；MUST NOT 把进程存在或单次健康 HTTP 200 当作完整就绪判定。

#### Scenario: 配置无效或默认配置回退
- **WHEN** 配置无效、出现 invalid 备份、实际模型/上游/端口不匹配、额外 provider 或意外监听
- **THEN** SHALL 在启动 Codex 或发送模型请求前失败并回收资源
- **AND** MUST NOT 接受默认 10100 端口、默认 provider 或仅凭版本输出判成功

#### Scenario: 禁用无关运行功能
- **WHEN** 生成并启动本次 OpenCodex 配置
- **THEN** SHALL 关闭运行期更新、定时模型刷新、Claude intercept、无关客户端集成及模型/provider fallback，并验证实际行为
- **AND** SHALL 使用独立 OPENCODEX_HOME 和 CODEX_HOME，不修改共享用户配置，不执行服务安装或交互初始化
- **AND** Codex 配置 SHALL 显式指定本次受控 URL、模型和 Responses 协议，不依赖第三方修改用户配置

#### Scenario: 动态 profile 即时使用
- **WHEN** 配置所有者新建有效个人 profile 后首次执行 Codex CHAT
- **THEN** SHALL 直接从执行快照生成专属配置并启动代理
- **AND** MUST NOT 要求人工注册 OpenCodex provider、刷新共享注册表或重启部署服务

#### Scenario: 不同用户并发执行
- **WHEN** 不同用户的 Codex CHAT 任务同时领取
- **THEN** SHALL 校验各自的持久化身份及 profile 归属，使用各自快照与独立受管目录、端口和本地 token
- **AND** MUST NOT 读取共享默认 profile、串用凭据或回退其他用户配置

### Requirement: CHAT 推理回传必须有界验证且无损转发
自有准入 SHALL 仅接受固定版本矩阵内的 reasoning item 与 `ocxr1` envelope，以严格类型、编码和资源边界验证后原字节转发，转换仍由第三方实现。编码前缀 MUST NOT 被视为来源签名或认证。

#### Scenario: 隐藏推理伴随真实工具闭环
- **WHEN** 上游产生带推理载荷的工具调用，Codex 执行工具后带回合法 reasoning 和工具结果
- **THEN** SHALL 校验通过并保持推理载荷、item 顺序、角色、tool call_id 与结果关联，继续请求直至最终完成
- **AND** SHALL 覆盖至少两轮工具交互及 reasoning 穿插的并行工具，不因中间 reasoning item 丢弃或重置关联状态

#### Scenario: 严格支持矩阵
- **WHEN** 输入包含 reasoning item 或 envelope
- **THEN** SHALL 仅接受已验证 item 字段、summary/content 文本结构及状态值；支持当前 CHAT 的 txt 载荷，sig/red/upd 只有经过固定版本往返验证才开放
- **AND** SHALL 拒绝未知字段/版本、krc/nat、原生密文、非法 base64/UTF-8/JSON、重复键、空对象、类型错误和未知工具引用，不静默过滤或转换为普通消息
- **AND** SHALL 区分合法空文本与缺失字段，不把前缀匹配当作完整结构校验

#### Scenario: 固定 CLI 的可空内容和第三方推理保留配置
- **WHEN** 固定 Codex 以 content 缺省、null 或合法 reasoning_text 数组回传 txt envelope
- **THEN** SHALL 按已验证矩阵接受；summary 仍须符合 summary_text 数组规则
- **AND** 受管 OpenCodex provider SHALL 为当前模型配置 preserveReasoningContentModels，并以空 requiresReasoningPlaceholderModels 禁止生成占位推理；真实往返测试 SHALL 检查非空推理文本被上游收到，空文本不被补造

#### Scenario: 输入预算
- **WHEN** 收到接近或超过限额的推理回传
- **THEN** SHALL 保持请求 2 MiB 上限，解码前限制单 envelope 编码至 2 MiB，解码后至 1.5 MiB，嵌套最多 8 层且每请求最多 256 个 reasoning item
- **AND** SHALL 以实际字节和计数校验，超限给出稳定原因，不先无界解码或额外持久化推理内容

#### Scenario: 验证不改变转换语义
- **WHEN** 请求通过准入
- **THEN** SHALL 向 OpenCodex 转发与收到的一致的原始 bytes；不得重写、截短、删除或重排消息和 reasoning
- **AND** SHALL 保留既有模型/token/Host/路由限制及请求隔离，不接受任意上游或切换其他协议

### Requirement: 桥接准入拒绝必须产生可信最小诊断
Guard SHALL 将封闭白名单拒绝原因经受管控制通道传递给执行边界，并提供固定双语说明。HTTP/日志自由文本 MUST NOT 成为可信诊断来源。

#### Scenario: 合法编码以外的推理输入
- **WHEN** Guard 因未知密文、畸形 envelope、超限或关联错误拒绝
- **THEN** SHALL 在转发上游前拒绝并记录对应稳定原因，不能只留下无上下文 REQUEST_INVALID
- **AND** SHALL 不记录请求正文、推理载荷、源码、工具输出、URL、密钥或 token

#### Scenario: 控制资源与并发隔离
- **WHEN** 多个执行并发、重复拒绝或执行被取消
- **THEN** SHALL 每执行独立分配控制资源，固定首个有效主要原因且限制记录总量/长度；不向 Agent、代理或工具后代继承写端，结束时关闭并清理
- **AND** SHALL 不影响其他执行，不因诊断失败吞掉取消、超时、失去 attempt 或进程回收事实
