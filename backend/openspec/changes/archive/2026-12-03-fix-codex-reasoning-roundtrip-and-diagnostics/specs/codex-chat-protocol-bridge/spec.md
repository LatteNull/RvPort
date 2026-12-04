## MODIFIED Requirements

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

## ADDED Requirements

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
