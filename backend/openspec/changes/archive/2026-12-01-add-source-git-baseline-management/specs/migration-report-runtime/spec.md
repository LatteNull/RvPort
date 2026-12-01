## MODIFIED Requirements

### Requirement: 评估报告生成必须固定有效分析候选
后端 SHALL 复用既有评估报告阶段和 REPORT_GENERATE，在受管理基线 READY 时按四类分析有效性/依赖筛选及 migration-report-loop 第五类迁移来源规则创建不可变 manifest；MUST NOT 先要求人工 CONFIRMED。报告生成 SHALL 固定基线 generation、head、工作区身份及迁移结果/投影版本。

#### Scenario: 输入集合固定
- **WHEN** 创建报告事务成功
- **THEN** SHALL 固定 project/source revision、分析 run/result/context、所有候选证据与实际 AI 子集；Worker 不重新选择运行或回查可变个人状态决定输入

#### Scenario: 专项和依赖证据
- **WHEN** 输入包含专项 Finding 或依赖问题
- **THEN** SHALL 保存风险/原 verdict、双语证据、validation plan、多 occurrence 和依赖匹配证据；待核实候选保持不确定，不因用户选择升级

#### Scenario: 新数据边界
- **WHEN** 初始化并生成报告
- **THEN** SHALL 支持四类扫描及第五类 AI_MIGRATION_RESULT 合法来源快照，不兼容旧 SBOM_RESULT 或 MIGRATION_INPUT_REF 制品；第五类不得再制造扫描候选

#### Scenario: 部分分析与覆盖快照
- **WHEN** 固定普通或 AI 报告输入
- **THEN** SHALL 同时固定来源运行、taskStatus、analysisStatus、resultAvailable、inputOrigin、实际模式、coverage、assumptions、missingEvidence 和 limitations；缺口与候选分开，不凭缺口自动制造源码缺陷

#### Scenario: 待确认代码禁止报告创建
- **WHEN** 基线未初始化、正在编辑、有未确认提交或需要恢复
- **THEN** 标准和 AI 报告创建 SHALL 同时拒绝，不产生任务，历史 GET 和下载仍按权限开放

#### Scenario: 晚到报告与自动链
- **WHEN** 报告生成期间 head、基线或报告草稿生成基准被替代
- **THEN** SHALL 遵守原版本历史发布与并发冲突规则，不覆盖新报告/人工决定；自动链 SHALL 停止过期推进

### Requirement: 报告 readiness 必须表达来源模式与当前清单
后端 SHALL 统一报告 readiness、stage readiness、overview 和 latest 的有效性；源码门禁、报告来源资格与个人 AI 资格分开表达，不因历史报告可读而宣称新代码可生成报告。

#### Scenario: 生成前读取
- **WHEN** 用户查询 readiness 或 input-preview
- **THEN** SHALL 返回 active 源码、工作区状态及 head/baseline、四类分析与第五类迁移来源的状态/有效性/版本、候选数、继承排除数、实际 AI 数和双语原因，预览分页且无写入

#### Scenario: 没有合法发布分析
- **WHEN** 存在源码但没有有效合法发布产出
- **THEN** SHALL canGenerate=false；不能因 INCLUDED_FINDINGS 默认 SATISFIED 而允许生成

#### Scenario: 一类成功零问题
- **WHEN** 基线 READY，只有一个当前有效且合法发布的运行（含 PARTIAL）且候选数为零
- **THEN** SHALL canGenerateStandard=true，AI 资格独立，不能返回无确认输入阻塞；来源事实不得伪装成未运行

#### Scenario: 当前与最近任务
- **WHEN** 最新生成排队、失败或历史成功
- **THEN** SHALL 单独返回 latestGeneration 和 currentReport，不遮蔽仍有效当前基线报告；currentFixList 必须来自有效确认，不是问题总数
- **AND** 有候选 head 时 SHALL 标明未覆盖该 head，不将生成资格等同于历史报告读取资格

## ADDED Requirements

### Requirement: 报告继承计算必须使用不含展示证据的轻量查询
后端 SHALL 为 readiness、输入预览及生成报告的历史继承计算提供独立投影和映射，MUST NOT 逐项提取报告大 manifest 的 displayEvidence、加载整份快照后裁剪或自动补算展示证据。优化 SHALL 保持人工决定与继承语义，不通过提高前端超时或截断候选规避问题。

#### Scenario: 多条复核项与大快照
- **WHEN** 当前有效报告包含至少828条复核项且 manifest JSON 逻辑大小约52.8 MB或更大，用户查询生成资格
- **THEN** SHALL 使用不访问展示 manifest 的继承查询，保留完整候选/排除/AI输入计数，并通过独立本地数据库与HTTP性能回归，不依赖缓存命中或源码门禁提前退出

#### Scenario: 人工判断保持一致
- **WHEN** 条目具有人工来源、历史可靠继承标记、人工处置事件或与当前状态相符的确认记录
- **THEN** SHALL 保持 hasManualDecision 与原规则等价；自动AI分流不得当作人工决定，证据变化、歧义和跨源码继承限制不变
- **AND** 人工新增条目的源码定位、片段校验、说明、原始内容和恢复状态 SHALL 完整保留

#### Scenario: 预览及实际生成一致
- **WHEN** 相同固定来源和草稿版本分别用于 readiness、input-preview 和报告创建
- **THEN** SHALL 使用相同继承规则及轻量数据路径，排除数、AI输入数与实际生成一致；创建仍校验草稿版本和选择令牌，冲突不得静默继承

#### Scenario: 展示和历史读取不退化
- **WHEN** 查询复核列表、详情、确认清单或导出历史报告
- **THEN** SHALL 继续提供既有固定展示证据及来源标记，无历史展示快照时保留现有回退，不因继承查询裁剪而丢失展示信息

#### Scenario: 继承迁移状态
- **WHEN** 同源码同证据扫描项具有 migrationState/migrationRunId
- **THEN** 继承轻量投影 SHALL 保留这些标量及生效迁移版本，即使无人工决定；跨源码或失效映射不得沿用旧迁移状态扣减风险

#### Scenario: 迁移输入新增调用点
- **WHEN** AiMigrationReportSource 查询资格、冻结输入或执行复检
- **THEN** SHALL 分别使用轻量计数/摘要或迁移专用投影，保留真实所需证据及双轨ID，不逐项提取报告 manifest 或补算 displayEvidence

#### Scenario: 迁移回写并发
- **WHEN** 预览或报告创建后迁移状态投影发生变化
- **THEN** SHALL 用 migrationProjectionVersion 更新选择令牌和发布/自动链并发校验，不能仅依赖未被回写推进的旧草稿版本
