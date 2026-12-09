# KB 候选自动流转对接契约

本文件描述已实现接口，验收证据见 validation.md。代码路径相对 backend；配套工具根为仓库的 tools/kb-scanner。

## 查询与计数

- `GET /api/kb-scans/{scanId}/findings`：新增可选 `view`，枚举 CANDIDATES（默认）、ALL、EXCLUDED、HINTS。非法值为 HTTP 400 / FINDING_QUERY_INVALID；既有 page/pageSize/排序/筛选规则不变。
- `view` 在 SQL 分页之前应用，items 和 total 为同一条件；已有 status 参数保持原 Finding 状态语义。
- `GET /api/findings/{findingId}` 仍可读取被默认隐藏的原始项，沿用项目权限，不因为隐藏而 404；跨项目拒绝，不泄露存在性。
- 扫描响应新增可选 `findingCounts={policyVersion,raw,candidates,excluded,hints,uncertain,blocking}`。uncertain 含 partial/unknown/ambiguous 和资格字段缺失/冲突；其余确定候选不计 uncertain。该对象针对整次扫描，不能伪装为任意过滤页的统计。
- 原 `findingCount` 和 `summary.findings` 仍为原始数；`summary.issues` 为候选数，非已确认待修复数；`summary.hints` 和 `summary.inactiveOrGuarded` 分别为纯提示和明确排除数。
- 当前 26 项夹具：raw=26、candidates=21、excluded=4、hints=1、uncertain=21、blocking=0。默认页 total=21，ALL total=26，EXCLUDED total=4，HINTS total=1。不能把 21 写成“已确认需修复”。

## 自动进入评估

结果评估继续选择分析来源/报告模式；不新增逐条 KB 纳入操作。ready 来源即使候选为零也有效。预览和创建均自动提取候选，返回原始数、候选数、继承人工排除数、实际 AI 数；不混用这些分母。

AI 已确认问题默认待修复，疑似误报和证据不足默认待复核；不再在 KB 节点作一次人工判断。确定 inactive 的原始项不创建待复核项，也不伪造人工 EXCLUDE 事件。人工新增与既有复核批量接口不变，最终清单仍手动确认。

## 前端边界

本轮不改前端。现有无 view 请求会自动看到候选列表；“问题”卡片消费修正后的 summary.issues。“发现项”卡片使用原始数，仍可能显示 26，这是审计规模而不是待修复数量。未来如需“全部/已排除/提示”切换，使用同一 GET 的 view 参数，不新增写接口。

UI 目前将 actionableCount 赋值为 blockingCount，二者不能解释为相同业务概念；本轮只记录对接要求，后端须保留独立 counts。不通过篡改 blocking 或原始 findingCount 迎合旧显示。

旧扫描制品与报告下载保留生成时事实；新 API 派生统计使用 policyVersion 标识，不能回写旧 JSON。生成新报告时冻结本次策略和计数。已保存报告、AI 结论和人工审计不因切换 view 改变。

## 联调夹具要求

共同固定正常问题、完整排除、纯提示、partial/unknown/ambiguous、低风险未知、actionable=false 的未知、字段缺失/矛盾、多 occurrence 和多 target 的混合记录；工具与后端在对应独立根各维护测试。

必须验证 26→21 案例、全部确定排除的零候选、相同符号不同位置/配置不串用、旧人工 TO_FIX 不复活新扫描排除项、MANUAL 项不被误删，以及至少 800 项/50 MiB 的分页统计与报告选择。扫描、报告、AI、修复清单各计数均需标明语义，不能仅断言总数下降。
