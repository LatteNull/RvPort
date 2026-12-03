## ADDED Requirements

### Requirement: 报告必须明确终止确定性桥接准入失败
REPORT_GENERATE SHALL 将可信 guard 拒绝映射为 REPORT_AI_BRIDGE_REQUEST_INVALID，通过既有任务及报告授权接口提供真实 attempt/批次诊断并结束自动重试；不放宽固定输入、检查点和完整发布标准。

#### Scenario: 首批或中间批次准入拒绝
- **WHEN** 任一批次收到有效的确定性 guard 拒绝事件
- **THEN** SHALL 保留 task/report/attempt、batchIndex/batchNumber/totalBatches、已验证数量、reasonCode 和 retryable=false，任务进入明确失败终态
- **AND** SHALL 不自动重投、不记为成功检查点、不发布残缺增强报告、不将未完成项填为 INSUFFICIENT_EVIDENCE

#### Scenario: 临时错误继续有界恢复
- **WHEN** 故障可重试或无法确认根因且现有策略允许恢复
- **THEN** SHALL 保持原触发者、固定计划/配置、已验证检查点、累计预算与真实 attempt，仅补执行未完成批次
- **AND** SHALL 预算耗尽明确终止，重复投递不复活终态，不以本次新错误分类覆盖未知上游故障

#### Scenario: 历史与现有用户数据
- **WHEN** 读取本次修复前的失败或成功报告，或新增强任务失败
- **THEN** SHALL 不推断回填旧失败原因，不修改已发布成功报告、人工决定和确认清单；STANDARD 和既有权限继续成立
- **AND** 当前 summary、追加任务日志和项目 SSE SHALL 表达一致的安全原因和重试决定，不要求新增前端操作

### Requirement: Codex 推理工具闭环必须由完整本地报告验收
本修复 SHALL 使用锁定真实 Codex 0.165.0/OpenCodex 2.94.0、固定源码与扫描输入及本地可控 CHAT 模型完成工具闭环、完整报告与失败恢复验证；简单文本 OK 或模拟 Adapter 结果不得代替。

#### Scenario: 单批真实工具读取与结果生成
- **WHEN** 独立验收项目包含至少 22 个 AVX 同类有效扫描项
- **THEN** SHALL 经真实 CLI 读取固定源码及证据，至少两轮工具回传携带受支持 reasoning，写出完整结果且全部唯一 ID、引用、双语说明通过后发布
- **AND** SHALL 保留上游轮次、工具实际执行、源文件完整性、版本、计划、资源及发布证据；推理正文不落公共诊断

#### Scenario: 多批次成功与故障
- **WHEN** 至少 65 项且多于两批的独立输入触发完整成功、中途瞬时失败后恢复、确定性拒绝或预算耗尽
- **THEN** SHALL 分别验证完整发布、检查点复用、确定性错误一次终止和残缺结果禁止发布，累计预算及身份不重置

#### Scenario: 真实 profile 复跑与证据边界
- **WHEN** 本地具备授权且可访问的同一真实模型配置
- **THEN** SHALL 在独立验收 stack 使用固定 22 条扫描及源码副本验证完整报告，凭据仅通过临时私密配置使用，不修改用户正在测试的 stack
- **AND** 外部服务不可用时 SHALL 明确记录该项未完成及缺少证据，不以可控上游结果宣称真实模型完整验收通过

#### Scenario: 单元覆盖率和全量本地交付
- **WHEN** 实施交付本修复
- **THEN** SHALL 在 Docker 执行默认独立 Java/自有 Python 单元测试，纳入未加载自有代码及新增可执行夹具，整体和完整受影响模块行/分支均至少 90%，验证 JaCoCo 实际采集和缺失报告门禁
- **AND** SHALL 在仓库根完成当前源码完整 Compose 构建及独立 stack 一次 up -d --wait，检查默认服务、Worker、沙箱、probe、动态 profile、DSH/OpenCode/原生路径及子进程清理，不新增常驻代理服务
- **AND** SHALL 记录命令、结果、覆盖率 covered/total、报告位置、镜像/源码/锁文件标识和真实/模拟测试边界；不修改前端、工具源码或远程环境，失败项不得勾选完成
