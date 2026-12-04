## Context

2026-12-02 的本地排查确认以下事实：

| 证据 | 观察结果 | 结论边界 |
|---|---|---|
| 最新失败报告任务 | 22 个条目、1 批；三个真实 attempt 均在约 10–12 秒后 exitCode=1；未超时、清理完成 | 原任务没有保留 stderr 安全摘要，不能回填其准确原始拒绝细节 |
| 同一 profile 的 DSH 报告 | 完整成功 | DSH 不经过 OpenCodex，不代表 Codex 多轮兼容 |
| 独立容器、固定 Codex/OpenCodex、可控模型 | 沙箱内外简单文本成功 | 安装及基础沙箱不是普遍阻塞项 |
| 同一真实 GLM-5.3-FlashX profile | 简单文本成功；工具真实读写成功，下一轮失败 | 已复现与报告所需工具闭环相符的阻塞 |
| 仅在独立诊断副本打印白名单拒绝原因 | 下一轮携带 reasoning item，命中 ENCRYPTED_INPUT_UNSUPPORTED | 已确认自有 guard 与固定版本回传行为不兼容；未重跑原 22 条完整报告 |

本地诊断材料位于仓库根 `.migration-reports/codex-report-diagnosis-20261202/`，不入库。测试须将必要结构重新构造为不含用户源码、凭据或真实推理正文的确定性夹具，不能把现有诊断日志整体提交。

执行链为 `ReportAiReviewRuntime → CodexAgentRuntimeAdapter → supervisor → opencodex_runtime → Guard → OpenCodex`，实际 Codex 子进程进入报告沙箱。Guard 验证完整 Responses 请求，随后原字节转发。当前 guard 允许 `include=[reasoning.encrypted_content]`，却拒绝所有历史 `encrypted_content` 以及 `type=reasoning`。OpenCodex 2.94.0 的 `responses/reasoning-envelope.ts` 和桥接实现使用 `ocxr1:` + base64(JSON) 携带推理信息；该前缀本身不是加密签名或来源证明。

当前 supervisor 只为直接报告沙箱传递状态 FD；CHAT 路径没有将 guard 拒绝原因带入可信控制通道。`AgentExecutionFailure` 识别执行事实及固定 DSH 终态，不识别 Codex guard 失败，最终只有采集字节数和 UNKNOWN。

## Goals / Non-Goals

**Goals:**

- 恢复固定 Codex/OpenCodex 的 CHAT 工具多轮语义，覆盖报告完整文件读取和结果写出。
- 有界验证真实需要的 reasoning 回传结构，保留消息、工具 ID、推理载荷及顺序，无损交给第三方处理。
- 将受管 guard 的确定性拒绝变成可关联、双语、不可重试的安全诊断。
- 默认独立单元测试和受影响完整模块行/分支至少 90%，加真实 CLI、数据库和独立 Compose 证据。

**Non-Goals:**

- 不提供通用原生加密 reasoning、远端 compaction、WebSocket 或其他新模型能力。
- 不解密、展示或持久化推理正文；不把 reasoning 当报告证据或复核结论。
- 不改前端、工具源码、用户模型绑定、现有报告/清单、远程环境或当前本地用户 stack。
- 不新增代理基础设施，不升级依赖、不新增第三方补丁，不自行实现 Responses/CHAT 转换。

## Decisions

### 1. 以版本化矩阵定义准入例外

维持完整输入的无状态回传。只对 `route=OPENCODEX`、固定并校验通过的版本组合开放 reasoning item；原生 Responses Adapter 不套用此例外。

- 支持 `type=reasoning` 中当前固定桥接可产生的 `id`、`summary`、`content`、`encrypted_content` 及经 fixture 验证的状态字段。字段、类型、文本数组和状态值明确列白名单。
- 优先覆盖本次 CHAT 路径的 `ocxr1` / `txt` 回传；`sig`、`red`、`upd` 只有在固定版本 CHAT 路径往返夹具通过后才纳入同一矩阵。`krc`、`nat`、未知 envelope 字段和原生不透明密文保持拒绝，不因第三方 decoder 能容错就自动接受。
- base64 必须合法，解码为严格 UTF-8、无重复键的 JSON 对象；不得接受空对象、错误字段类型或未知版本。空文本是合法文本值，不能据 truthiness 混淆合法与缺失。
- 纯文本 reasoning item 只在固定桥接往返实际验证的形状内支持，不能通过缺少 envelope 绕过结构检查。不得删除 envelope 后伪装成普通文本。
- 保持请求整体 2 MiB 上限；解码前限制单 envelope 编码字节不超过该上限，解码后不超过 1.5 MiB；嵌套最多 8 层、每请求 reasoning item 最多 256 个。实施须测试边界与真实 fixture，并在对接文档公布限额。不得先进行无界解码再检查。
- reasoning item 不改变 calls/outputs 关联状态。未知或重复 call_id、缺少结果、错误工具名称与参数仍拒绝；有 reasoning 穿插的合法并行工具闭环正常通过。
- 验证后转发原始请求 bytes；不重新序列化、更改角色、重排 item、删除字段或改写第三方 SSE。`ocxr1` 仅表示受支持编码，不声称它具有签名认证；请求身份仍由本次 token、固定模型、loopback 路由和隔离生命周期限定。

考虑过禁用/丢弃 reasoning、放开任意 encrypted_content、升级或修改 OpenCodex。前两者会丢失语义或扩大能力边界，后者暂无必要：现有第三方已经提供对应处理，问题发生在自有 guard。

实施验证补充：固定 Codex 会把无可见推理正文序列化为 `content:null`，因此 content 缺省、null 或合法 reasoning_text 数组均纳入矩阵，summary 仍须为合法数组。只开放已验证的 `{"txt":string}` envelope；纯文本及 sig/red/upd/krc/nat 均未开放。通用 OpenCodex provider 默认不会重放 reasoning_content，执行级配置须设置 `preserveReasoningContentModels=[当前模型]` 与 `requiresReasoningPlaceholderModels=[]`，由第三方保留已收到的推理文本，不生成占位内容。真实两轮工具验收检查上游收到的历史 reasoning 数量，避免仅凭工具执行成功误判语义已保留。

### 2. 控制通道只传自有组件事实

扩展现有 supervisor 状态通道，使 Java 显式选择受管 OpenCodex 监管路径时可把写端交给 `opencodex_runtime`。Guard 的拒绝事件通过进程内回调写入该通道，禁止从 HTTP 客户端、stderr、模型或工具输出读取“可信原因”。

- 新记录有版本、受管组件、固定 reasonCode 和 HTTP 状态，内容来自封闭白名单；不包含请求值、envelope、源码、工具输出、URL、密钥或堆栈。
- FD 只到受管 Python 监管层，不能传给 Codex/OpenCodex、工具后代或暴露在 Agent 环境中；检查 `pass_fds`、`close_fds`、环境过滤、继承位及临时文件权限，保持报告降权隔离。
- 复用单执行状态资源，所有执行/attempt 独立；控制记录总量不超过 16 KiB、每条不超过 1 KiB。首个有效主要拒绝原因固定；重复不无限追加，损坏、未知、超限或缺失记录标为不可确认，不能据此构造“不可重试”结论。
- 原有 supervisor 和沙箱信号保持兼容。取消、失去 attempt 遵循原控制流；清理/落库失败保留为次要事实，不覆盖已确认主因；真实超时仍保留 timedOut 和实际计时。
- HTTP 拒绝响应可保持 REQUEST_INVALID 外层码，附加白名单 reasonCode 和固定双语说明；即使响应被 Agent 改写或回显，也不能影响可信分类。

选择扩展控制通道而不解析 Codex 错误文本，是为了避免源码或工具回显相似错误就改变重试策略。

### 3. 分类、接口和重试保持一致

详细契约见同目录 `contracts.md`。报告确定性准入错误统一为 `REPORT_AI_BRIDGE_REQUEST_INVALID`，`category=INVALID_REQUEST`、`component=BRIDGE_ADMISSION`、`phase=REQUEST_ADMISSION`、`retryable=false`。具体原因放在稳定 `reasonCode`，保留 `route=OPENCODEX`、实际退出码/来源、批次和 attempt 身份。非报告调用复用诊断事实，外层 probe 状态/响应保持兼容。

通过既有任务错误、追加任务日志、报告 summary/review 摘要提供诊断，不新增 endpoint。新增字段可选，保留 `report-ai-execution-diagnostic.v1` 既有字段语义。摘要最多 2048 UTF-8 bytes，单诊断最多 16 KiB；使用白名单双语模板，而非保存脱敏不充分的原始 stderr。reasonCode 仅来自可信控制事件，不把所有 exitCode=1 强行分类为请求错误。

Guard 确认拒绝后，Worker 第一次执行失败即结束，不再次自动投递；人工修正后发起新任务。临时模型故障、无法确认的 UNKNOWN 和累计时间/attempt 预算保留现有有界策略。确定性失败、临时恢复和重复投递分别验证，不能让宽泛 UNKNOWN 掩盖新原因。

### 4. 复核发布和身份不变

报告仍使用触发者个人配置、固定 manifest/源码、完整输入计划、检查点和真实 attempt。失败批次不入成功检查点，不将未执行条目标为证据不足。只有全部预期唯一 ID 和证据通过验证后发布完整增强报告；已有成功报告、人工决定、确认清单以及 STANDARD 不受失败新任务影响。

不修改历史失败的记录，也不复活旧任务。旧实现没有记录的准确原因仍视为缺失，本次复现只能解释已验证的故障机制。

### 5. 验证分层且有独立资源

1. Python 单测覆盖 guard 解析、无损转发、控制回调和 supervisor；Java 单测覆盖控制记录解析、分类、报告传播和重试。统计纳入未加载自有源文件及新增可执行夹具。
2. 固定真实 Codex 0.165.0/OpenCodex 2.94.0 + 本地可控 CHAT 模型，产生真实 reasoning 流及工具调用，至少两轮工具回传，再正常结束。验证上游实际收到后续请求、tool call/result 对应及 `output/results.jsonl` 内容，不以退出码 0 或单次文本 OK 代替工具闭环。
3. 独立数据库/对象存储/队列/Worker 跑至少 22 条 AVX 同类报告；另设至少 65 条、多于两批的案例，验证完整成功、中途临时失败后检查点恢复、确定性拒绝和预算耗尽均不发布残缺报告。复用原有 >=800 条 DSH 夹具，影响共享逻辑时保留其回归，不用它替代 Codex 专项。
4. 可访问且仍获授权时，在独立验收 stack 使用同一真实 profile 和固定 22 条扫描/源码副本复跑，凭据通过临时私密配置传入且不进 fixture/公开日志；不更新用户当前 stack。真实服务不可用时记录阻塞，不能把模拟上游成功说成真实 GLM 完整报告成功。
5. 默认 Docker unit-test 入口执行 `mvn -B clean verify`，Java JaCoCo 和自有 Python 实际采集、报告存在性与门禁均验证；整体和完整受影响模块行/分支均至少 90%。第三方原包和生成代码按既有明确规则排除，自有准入/脚本/夹具不能排除。
6. 仓库根顺序完成全部默认 Compose 服务构建，独立 project/network/volume/端口/账号一次 `docker compose up -d --wait`。核查默认服务、Worker 心跳、沙箱、动态 profile、probe、原生 Responses、DSH/OpenCode 代表性路径、无新增代理端口及子进程清理。不连接真实 SSH，不执行远程测试。

## Risks / Trade-offs

- 误把编码前缀当认证或放宽未知能力 → 明确格式与身份分离，白名单和负向回归，不允许任意密文。
- 校验与第三方容错行为不同 → 以固定版本实际往返夹具约束；发现新形状先提供失败原因，不静默丢字段。
- 控制 FD 泄漏给 Agent → 最小继承、降权与权限检查，并用尝试伪造诊断的工具夹具验收。
- 新限额阻断合法长输入 → 保留请求总上限，统计 UTF-8/base64/解码边界，超限给出稳定原因；不能盲目提高预算。
- 真实模型非确定性 → 本地可控模型提供必达回归，真实复跑单独记录，不用重试掩盖失败。
- 回滚后重新暴露旧 guard 不兼容 → 历史制品保持可读，回滚镜像不回写诊断；明确告知 CHAT 多轮能力退回旧限制。

## Migration Plan

无需数据库迁移或用户配置调整。实施完成后先通过独立本地验收，再按后续明确部署指令替换用户环境镜像；本次提案不部署。控制记录 parser 保留对旧信号的读取，历史诊断新字段为空。回滚仅回滚镜像，不删除任务/报告/检查点，不自动重放失败任务。

## Open Questions

不需要用户再作产品决策。实施初段必须把真实 CHAT 回传 envelope 的字段形状整理为无敏感正文 fixture，并证明所开放形状由固定 OpenCodex 往返支持；未证明的形状保持拒绝。若需要扩展第三方能力或补丁，提交新的证据和范围说明，不将其视为本计划已授权。
