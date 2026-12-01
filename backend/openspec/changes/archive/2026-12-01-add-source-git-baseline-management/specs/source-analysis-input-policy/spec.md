## MODIFIED Requirements

### Requirement: 源码分析必须独立于可选构建步骤
后端 SHALL 允许受管理源码基线 READY 且固定源码及必需本地工具/profile 已就绪的 KB、浮点和内存序分析启动，不强制 x86 构建、远程环境、编译数据库或 bitcode；MUST NOT 新增跳过动作、状态或伪造构建。

#### Scenario: 只有源码
- **WHEN** 项目基线 READY，没有构建和远程环境绑定，但源码及工具/profile 可用
- **THEN** 三个源码分析 SHALL 可以创建，运行使用内部源码计划；x86 状态仍为未执行，依赖分析继续受其硬前置约束

#### Scenario: 前置构建失败
- **WHEN** x86 构建失败、取消、超时或仍在运行，且源码基线 READY
- **THEN** SHALL 保留真实构建状态且允许源码模式分析，不自动补建、不制造 SKIPPED

## ADDED Requirements

### Requirement: 所有扫描必须遵守同一源码基线门禁
KB、强弱内存序、浮点和依赖分析 SHALL 共用受管理基线资格判断，在 API、Worker、重试和结果发布阶段校验源码身份；显式指定旧 revision MUST NOT 绕过门禁。

#### Scenario: 候选提交或编辑阻止扫描
- **WHEN** 工作区为 UNINITIALIZED、EDITING、BASELINE_PENDING 或 RECOVERY_REQUIRED
- **THEN** 四类分析 SHALL 返回稳定的双语阻塞原因，创建请求不产生任务；依赖分析同时保留其 x86 独立要求

#### Scenario: 排队期间源码发生变化
- **WHEN** 任务创建后尚未执行，head、baseline generation 或必需输入身份已被替代
- **THEN** Worker SHALL 明确终止过期任务，不读取新代码运行旧任务，也不无限重投

#### Scenario: 执行中发布新提交
- **WHEN** 已运行任务的固定版本仍可读取但项目发布新 head 或新基线
- **THEN** SHALL 允许保存该任务原版本的历史结果，禁止冒充新代码的当前结果或推进过期自动链
- **AND** 历史查询 SHALL 表达其输入身份和与当前源码的关系
