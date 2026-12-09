## ADDED Requirements

### Requirement: KB 候选资格必须保留未知并自动排除确定不适用项
后端 SHALL 使用版本化 `kb-candidate-v1` 策略，按已保存合法结论将原始 finding 划为 CANDIDATES、EXCLUDED、HINTS。EXCLUDED 须满足 status=inactive、actionable=false、blocking=false 且无内部矛盾；HINTS 须非 inactive、status=complete、severity=info、actionable=false、blocking=false 且无未决字段；其余 SHALL 保留为候选。MUST NOT 按 AI DONE、修复标记、低风险或单个 false 字段猜测安全排除。

#### Scenario: 明确排除不再作为问题出现
- **WHEN** 当前有效结果已明确 inactive 且结构化结论一致
- **THEN** SHALL 保留原记录但退出默认问题列表、问题计数和新报告候选，不要求人工再确认。

#### Scenario: 未知和矛盾不漏报
- **WHEN** 结论 partial/unknown/ambiguous，或资格字段缺失、类型非法、status=inactive 却 blocking=true
- **THEN** SHALL 保留候选和缺口/冲突信息，SQL NULL 或 actionable=false 不得使其消失。

### Requirement: KB 默认列表与聚合计数必须使用同一准入谓词
GET findings SHALL 支持 view=CANDIDATES|ALL|EXCLUDED|HINTS，缺省 CANDIDATES，非法值为 400 FINDING_QUERY_INVALID。SHALL 在数据库分页前应用 view 与既有筛选，保留原 status 参数语义、排序和权限；total SHALL 使用相同谓词。

#### Scenario: 混合分页
- **WHEN** 26 个原始项包括 4 inactive、17 partial、4 unknown 和 1 纯提示
- **THEN** SHALL 默认 total=21、ALL=26、EXCLUDED=4、HINTS=1；跨页无因后置过滤产生的空洞或重复。

#### Scenario: 明细与授权
- **WHEN** 有权用户通过原 finding ID 查看已隐藏项，或无权用户访问其他项目任一 view
- **THEN** SHALL 分别保留可追溯详情或拒绝越权，不能借计数泄露其他项目内容。

### Requirement: KB 原始数候选数和不确定数必须分离
扫描读模型 SHALL 返回可选 findingCounts(policyVersion,raw,candidates,excluded,hints,uncertain,blocking)，满足 raw=candidates+excluded+hints，uncertain/blocking 为候选子集。findingCount/summary.findings SHALL 保持原始数，summary.issues SHALL 为候选数，MUST NOT 表述为人工或 AI 已确认问题数。SHALL 按逐行结构化证据聚合，不重复解压同一大型扫描快照。

#### Scenario: 新旧读取与历史制品
- **WHEN** 读取已有合法 V2 扫描，或下载已保存的历史 JSON/HTML
- **THEN** API SHALL 标注派生计数策略而不回写原记录；原制品 SHALL 保持原字节和生成时统计，新生成制品与 API SHALL 遵守同一新口径。

#### Scenario: 大快照分页
- **WHEN** 至少 800 项且原始快照至少 50 MiB
- **THEN** SHALL 以数据库过滤/计数完成有界页查询，不先加载完整来源或复用展示证据查询做资格判断，并通过设计规定的性能门禁。
