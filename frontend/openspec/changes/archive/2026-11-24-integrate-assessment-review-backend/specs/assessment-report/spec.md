## REMOVED Requirements

### Requirement: 报告纳入状态必须在列表与详情保持一致

**Reason**: 后端已退役来源节点级 migration-input 确认，人工处置改为报告版本内的统一复核草稿。

**Migration**: 来源列表与详情保持只读；用户在结果评估工作台纳入或排除具体报告条目。

### Requirement: 评估报告信息层级

**Reason**: 旧模块—文件—Finding 组织与省略块接口已由全局复核草稿和固定源码分段接口替代。

**Migration**: 使用服务端复核工作台信息层级，保留真实源码、明确状态与不可读原因；不再请求 code-modules 或旧 code-files context。

## MODIFIED Requirements

### Requirement: 当前报告生成与历史

评估报告 SHALL 使用报告专用 readiness、任务事件和 latest 区分当前报告、最近一次生成尝试、旧 Context 报告和尚未生成；历史详情 SHALL 按报告固定版本读取，不使用已退役的 migration-input 节点接口。

#### Scenario: 生成报告

- **WHEN** 当前分析来源满足生成条件且用户选择模式
- **THEN** SHALL 提交服务端 selectionToken 与重新生成基线，创建可恢复任务，随后读取 currentReport 和完整报告详情。

#### Scenario: 最近一次生成失败

- **WHEN** latestGeneration 失败而 currentReport 仍有效
- **THEN** SHALL 展示失败任务与上一份可用报告，不把失败当成报告丢失或成功。

#### Scenario: 浏览历史报告

- **WHEN** 用户选择历史报告
- **THEN** SHALL 按 reportId 读取固定报告、复核条目及源码，不把历史报告当作当前 Context 结果，也不提供写操作。

#### Scenario: 从当前概览进入历史

- **WHEN** 当前报告加载失败、受阻、执行中或已有结果
- **THEN** SHALL 保留独立的历史入口，按项目查询报告列表；选择记录后以 reportId 读取详情，返回时恢复当前概览。

### Requirement: 报告异步生成过程可见

报告工作台 SHALL 使用服务端任务状态、项目事件和 latest 展示独立过程态与完成结果，不读取本地生成标记。

#### Scenario: 首次生成或重新生成

- **WHEN** 用户提交首次生成或重新生成且服务端任务尚未完成
- **THEN** 页面 SHALL 展示独立的生成中视图，阻止重复提交
- **AND** 页面 SHALL NOT 显示虚构百分比
- **AND** 完成后 SHALL 进入报告工作区

#### Scenario: 刷新已生成报告

- **WHEN** 用户重新打开已有报告的工作台
- **THEN** 页面 SHALL 从服务端 latest、currentReport 与任务状态恢复当前结果
- **AND** 页面 SHALL NOT 将本地标记作为恢复依据

## ADDED Requirements

### Requirement: 服务端复核工作台信息层级

评估报告 SHALL 以服务端全局问题列表、固定源码目录、只读 Monaco 和复核依据组成工作台，统计来自 draftSummary 与 filteredSummary，不再展示旧模块组织视图或推导迁移结论。

#### Scenario: 全局列表与三栏源码阅读

- **WHEN** 成功报告存在复核草稿
- **THEN** SHALL 提供服务端搜索、筛选、排序和分页，并允许收起列表；文件树包含零发现文件，列表范围不受选中文件限制。
- **AND** SHALL 使用标题和路径搜索的准确说明，不将当前页本地搜索伪装为全文搜索。

#### Scenario: 文件内切换问题

- **WHEN** 一个文件关联多个条目或多个条目指向同一行
- **THEN** SHALL 提供显示行号的分页式切换，每个条目独立；选择时同步证据与源码滚动，不使用 select 或额外角标。

#### Scenario: 读取真实分段源码

- **WHEN** 文件可读或超过单段范围
- **THEN** SHALL 按固定报告版本读取真实源码片段和绝对行号；不可读时保留问题并说明原因，不向模型插入虚构源码。

### Requirement: 结果评估生成应以当前分析来源和模式就绪状态为准

前端 SHALL 使用报告专用 readiness 判断当前 Context、四类分析来源、模式可用性和重新生成基线；任一来源有效成功即可生成，包括零发现，不能依赖 `INCLUDED_FINDINGS` 数量或浏览器保存的生成标记。

#### Scenario: 当前分析成功但没有发现

- **WHEN** 任一来源的当前运行成功且发现数为零
- **THEN** SHALL 允许标准模式生成，并显示零候选预览，不要求先纳入问题。

#### Scenario: 尚无可用分析结果的生成入口

- **WHEN** 当前没有任何可用的完整分析来源
- **THEN** 前端 SHALL 在紧凑来源列表中展示未就绪状态，说明先完成一项分析后刷新，并禁用生成；刷新与生成 SHALL 位于同一操作区，不以“零候选”替代未就绪原因。

#### Scenario: AI 模式缺少个人配置

- **WHEN** `canGenerateAi` 为 false 且 `canGenerateStandard` 为 true
- **THEN** SHALL 解释 `aiBlockers` 并引导个人绑定，同时允许选择标准模式。

#### Scenario: 服务端就绪响应缺少必需字段

- **WHEN** 报告 readiness 未返回 `sources` 或 `aiBlockers` 数组
- **THEN** 前端 SHALL 展示可重试的数据不完整提示，不渲染崩溃，也不开放报告生成操作。

### Requirement: 复核草稿与最终清单应由服务端维护

前端 SHALL 展示服务端全局与过滤后统计，使用带版本和幂等键的统一单条/批量处置；确认 SHALL 读取全局待复核数并保存不可变快照，不能以 localStorage 或当前页推断确认状态。

#### Scenario: 跨页待复核

- **WHEN** 当前页已处理但其他页仍有 PENDING_REVIEW
- **THEN** SHALL 阻止确认并显示全局剩余数量。

#### Scenario: 全部排除或零发现

- **WHEN** 全局无待复核且 TO_FIX 为零
- **THEN** SHALL 允许确认空清单，并明确显示无需修复，不把构建或验证标记完成。

#### Scenario: 并发版本冲突

- **WHEN** 处置或确认返回 409
- **THEN** SHALL 刷新草稿和全局统计，保留用户可理解的重试路径，不覆盖服务端新版本。

#### Scenario: 同文件全部问题与重复行定位

- **WHEN** 文件关联多个问题，包含同一行的不同条目
- **THEN** SHALL 按报告、文件和草稿版本读取全部分页问题，展示所有源码位置并保留独立条目选择；不得仅标记当前全局列表页或当前选中项，同一行切换不同条目时右侧依据随之更新。

#### Scenario: 状态配色与文件汇总优先级

- **WHEN** 工作台展示问题复核状态或目录/文件关联多种复核状态
- **THEN** SHALL 在统计、列表、源码选中问题背景与详情使用一致的状态颜色，保留原生光标行高亮；节点只展示一个汇总状态，优先待修复，其次待复核，再次已排除。

#### Scenario: 选择问题后滚动定位

- **WHEN** 用户选择问题或位置，包括同行不同条目、重复点击当前条目
- **THEN** SHALL 使源码面板进入可见区域，并在编辑器就绪及对应分段加载后滚动到目标绝对行；后台读取不得触发无意滚动。

#### Scenario: 收起列表后的高度与自动换行圆点

- **WHEN** 用户收起全局列表或源码长行自动换行
- **THEN** SHALL 保留舒适的基础浏览高度，只有固定底栏上方剩余空间更大时才向下扩展，不因剩余空间较小而压缩浏览区；每个有问题的逻辑源码行只显示一个圆点，不因换行或同行多个问题重复绘制。

### Requirement: 人工补充应使用报告固定源码

前端 SHALL 浏览报告固定版本的已知文件，按服务端 context 内容建立 Monaco 选区，提交 fileKey、内容 hash、1-based UTF-16 半开 range、描述和修复原因；不可读源码禁止补充，无定位问题仍留在全局列表。

#### Scenario: 零发现文件框选

- **WHEN** 已知文件没有扫描发现且源码可读
- **THEN** SHALL 允许选择合法片段新增人工待修复项，并刷新全局列表与统计。

#### Scenario: 源码版本变化

- **WHEN** 服务端拒绝过期 hash 或 Context
- **THEN** SHALL 保留输入文字，提示重新读取源码或当前报告，不使用浏览器旧片段强行写入。
