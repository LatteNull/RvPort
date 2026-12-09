## Context

当前 `KbScanRepository.findingFilter` 只有业务字段过滤，默认返回所有命中；`ReportInputSelectionPolicy.source` 对 KB 不作候选筛选；`ReviewSnapshotFactory` 将候选初始化为复核项。AI 迁移投影阶段已有 inactive/提示排除，但太晚，不能代替扫描与报告入口的一致规则。

本地固定案例包含 26 项：4 inactive、17 partial、4 unknown、1 comment-only-hint，原 issues=25、blocking=0。目标是自动保留 21 项候选，不把它们说成 21 个已确认问题，也不让用户先在 KB 页面筛选一次。

## Goals / Non-Goals

目标：确定不适用项自动退出问题流程；不确定项自动进入评估；列表、计数、readiness 预览、报告 manifest 和 AI 子集一致；保留证据追溯与一次人工复核。

非目标：不重新实现 Python 分支分析、不以 AI 修复 DONE 判断问题消失、不因低风险或数量多过滤候选、不增加 KB 确认按钮/写接口、不扩大为全源码 AI 主动审计、不修改其他分析准入、前端或远程环境。

## Decisions

### 1. 三类互斥资格，保留不确定性

策略标识为 `kb-candidate-v1`，以有效扫描运行中的结构化 conclusion 为准，三类按顺序判定：

| 类别 | 充分条件 | 默认问题列表 / 报告候选 |
|---|---|---|
| EXCLUDED | `status=inactive && actionable=false && blocking=false`，字段类型合法、结论无内部矛盾 | 不纳入 |
| HINTS | 非 inactive，`status=complete && severity=info && actionable=false && blocking=false`，无未决/矛盾字段 | 不纳入 |
| CANDIDATES | 其余记录，包括 partial/unknown/ambiguous、低风险问题、缺字段及矛盾记录 | 自动纳入 |

不得只按 actionable=false、blocking=false、severity=low、建议文本、AI DONE 或拥有目标实现排除。字段缺失或类型不合法走候选并保留诊断，不让 SQL 三值 NULL 将其丢失。backend 不解析巨大证明图重做静态证明，证明完备性由工具负责；backend 负责扫描来源有效性与结构化结论的一致性。若工具结论与 occurrence 存在已识别的冲突，工具应输出未知，不能保留确定排除。

KB 原始事实的排除不是用户 ReviewState.EXCLUDED，两者单独记录，不能伪造人工操作记录。AI 的 SUSPECTED_FALSE_POSITIVE 也不是工具的确定排除，仍进入人工待复核。

### 2. 列表、计数和接口

详见 [接口契约](contracts.md)。在既有 GET findings 上新增 `view=CANDIDATES|ALL|EXCLUDED|HINTS`，缺省为 CANDIDATES。既有 status 参数继续过滤数据库 Finding 的业务状态，不重解释为 conclusion.status。所有已有筛选与 view 相交，SQL 同一谓词先过滤再排序分页，total 使用同一查询条件。

互斥计数为 raw=candidates+excluded+hints；uncertain 是 candidates 中非完整结论或缺失/非法/矛盾结构的子集；blocking 是 candidates 中合法 blocking=true 的子集，两者允许交集。旧字段 findingCount/summary.findings 仍为原始总数，summary.issues 为候选数，summary.hints 为纯提示数，inactiveOrGuarded 为确定排除数。新增可选 `findingCounts` 返回 policyVersion、raw、candidates、excluded、hints、uncertain、blocking，所有字段为非负整数。

API 读模型可按已保存结构化结论派生上述统计，并返回策略版本；不更新原 findings 或已保存制品。旧扫描 JSON 的历史计数可能与新 API 派生计数不同，对接文档须明确；新工具输出与 API 必须一致。不要为修数字重新运行任务或改写不可变报告。

聚合读取每行已有轻量 evidence 中的 conclusionStatus/actionable/blocking/factKind 等，或等价的明确投影；不得把共享 scan-result/report 巨大快照重复提取到每条记录。优化路径须有真实 SQL 和 800 项大证据夹具证明，不能仅用 mock 耗时验收。

### 3. 自动报告准入，不新增节点人工确认

`Source.findings` 保留原始来源快照，`Source.candidates` 只取 CANDIDATES。用户可选择有效分析来源和普通/AI 模式，但无需逐条先纳入；即使旧节点存在确认/排除字段，也不得作为生成门禁。遵守 node-local-migration-input-confirmation 的退役规范，不恢复旧确认流程，也不借此重构其他节点。

readiness、selectionToken、预览计数和生成事务使用同一策略；将资格策略版本纳入报告输入策略身份及 manifest，Worker 使用固定 candidates，不重新读 latest、不因重试改变集合。更新策略后旧 selectionToken 必须被识别为过期，不复用旧幂等键创建第二份任务。人工排除继承决定实际 AI 子集，原始候选数与实际 AI 数分别表达。

同版本可靠匹配的人工决定仅对本次仍合格的候选继承；新扫描已确定排除的条目不得被旧 TO_FIX 决定重新注入新候选。旧报告及其人工审计仍只读保留。独立 MANUAL 条目沿用固定源码/片段匹配规则，不受 scanner 排除策略误删。AI 确认默认 TO_FIX，疑似误报/证据不足 PENDING_REVIEW，最终清单仍手动提交。

### 4. 零候选、历史与下游

所有原始命中均 EXCLUDED/HINTS 时，合法来源仍满足普通报告生成，生成空问题报告并允许显式确认空清单；不伪造“没运行”，不表示构建测试通过。AI 模式仍校验现有配置/执行资格，零实际 AI 子集不制造无意义模型调用；按既有空子集成功标准完成。

新报告摘要、HTML/JSON、草稿统计及后续迁移输入消费同一固定候选集合，原始扫描证据可通过固定来源快照/受控制品追溯。旧报告及其确认、下载不按新策略重算；是否为当前报告由包含策略版本的既有 Context 规则判定，历史可读和修复 diff 保留。不改变既有迁移读取报告可投影项的规则，也不新增确认清单硬前置。

### 5. 独立根与验证

工具根 `tools/kb-scanner` 的现有 change 负责分类和 summary、工具合同夹具；本根负责 HTTP、SQL、报告候选与消费。共享行为以工具夹具为来源，backend 保留等价消费者夹具并校验 policyVersion/关键字段及分类一致，不能以跨根修改清单绕过各自门禁。

单元覆盖规则对象、缺失/非法布尔值、冲突、范围参数、权限、SQL 条件、分页、输入选择、继承、空集合、幂等及策略版本。所有新增/修改模块有测试，整体及受影响模块行和分支均至少 90%，包含未加载自有源码，按原排除清单执行，不降低门槛。

先在 Docker 跑默认独立单元及 JaCoCo，再以专用 Compose project/network/volume 完整构建和一次 up -d --wait 验收；不连接用户数据、真实 SSH 或模型。大数据至少 800 项，报告/扫描快照至少 50 MiB，固定 2 CPU/6 GiB 条件下预热后串行 10 次，每页上限沿用接口，候选列表/统计 p95 < 2 秒且无 30 秒超时；记录 SQL、EXPLAIN、耗时与查询数量。若环境使阈值无法达成，记录失败，不降低阈值假通过。

## Risks / Trade-offs

- 错误过滤导致漏报 → 只用明确排除/提示充分条件，未知、缺字段及矛盾统一保留。
- 前端仍显示原始“发现项” → 保持字段含义，文档区分原始数和候选数；不承诺仅改后端就隐藏原始总数文案。
- 规则升级使旧报告不再当前 → 保留历史事实和下载，按策略身份更新当前有效性，明确需重新生成。
- Java/SQL/Python 各写一套后漂移 → 同一真值表及共享消费者夹具，SQL/Java/工具逐项对比。

## Migration Plan

按后续用户指令先实施本后端根，消费已有工具结构化结论；工具新投影仍由独立 change 实施。在独立 Compose 验证组合再交付。现有运行数据不清空，原始记录及历史报告不回写；现有 V2 结构可派生资格，不恢复旧退役格式。部署、sync、archive、commit/push 另按用户授权。实现与验收记录见 validation.md。

## Open Questions

无阻塞产品问题。具体是否需要轻量投影列或索引，由实施时真实 SQL 验收决定；不预设大规模迁移。


## 实施补充（2026-12-04）

本轮按用户指令先实施后端。现有工具结论已可消费，工具的新 summary 计数与 HTML 分区仍由其独立 change 完成；后端不得为它跨根改代码。组合验收区分现有工具真实结论消费与新计数合同，不声称工具新投影已交付。

轻量资格字段使用导入时保存的 conclusionStatus/actionable/blocking、finding severity；inactive 与 archReachability=selected/reachable/unknown/ambiguous/partial 冲突时保留候选。complete/info/不可操作/非阻断的纯提示即使 archReachability=unknown 仍为提示：注释不是待证明执行路径，不能把该字段孤立当作缺陷。blocking=true 且 actionable=false 视为矛盾。缺失或非法关键字段保留候选。策略版本同时冻结到 manifest，旧 manifest 缺版本按旧策略标识展示，不以当前常量重写历史。
