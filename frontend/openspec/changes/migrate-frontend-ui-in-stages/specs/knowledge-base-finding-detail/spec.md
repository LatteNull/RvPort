## MODIFIED Requirements

### Requirement: 诊断信息不干扰主要任务

系统 SHALL 将原始扫描数据保留为次级诊断入口，并为详情请求与代码上下文请求提供独立的加载和失败反馈。

#### Scenario: 紧凑展示决策与证据

- **WHEN** 用户打开 Finding 详情
- **THEN** 风险、阻塞性与置信度 SHALL 在头部同一决策信息区展示
- **AND** 判断置信度的标签与数值 SHALL 单行展示
- **AND** 代码查看器、位置选择与判断路径 SHALL 共享一个“证据工作区”标题，不重复展示同层级的“代码证据”标题
- **AND** 标准及宽屏桌面下判断路径与代码面板 SHALL 等高，紧凑桌面下 SHALL 取消等高限制
- **AND** 判断路径 SHALL 随内容自然展开而不设置内部滚动区域
- **AND** 证据双栏 SHALL 具有 400px 最小高度，右侧 Monaco SHALL 填充可用高度
- **AND** 当前位置状态和命中位置 SHALL 在标题右侧单行展示

#### Scenario: 按需查看扫描事实

- **WHEN** Finding 详情初次展示
- **THEN** 扫描事实 SHALL 默认折叠并提供可访问的展开入口
- **AND** 用户展开后 SHALL 能查看规则、事实、位置状态和发现时间
- **AND** 扫描事实 SHALL 位于建议下一步之后并使用无边框的次级样式

#### Scenario: 查看原始扫描数据

- **WHEN** 用户主动展开原始扫描数据
- **THEN** 系统 SHALL 以只读、格式化的方式展示原始 `evidence`
- **AND** 原始数据入口 SHALL 默认折叠并位于主要内容之后
- **AND** 原始数据入口 SHALL 与扫描事实使用一致的标题、图标和展开收起反馈
- **AND** 原始 JSON 代码块 SHALL 设置最大高度并在超出时内部滚动
- **AND** JSON SHALL 使用共享 Code Block，仅在展开后按需加载 Shiki 的 JSON 高亮，并支持查看行号和复制原文
- **AND** 滚动 SHALL 发生在具有明确高度上限的代码块视口内，内容不得反向撑高折叠面板

#### Scenario: 详情请求失败

- **WHEN** Finding 详情请求失败
- **THEN** 系统 SHALL 展示可理解的请求失败状态以及返回上一级或重试的恢复路径
- **AND** 系统 SHALL NOT 渲染不完整的详情骨架冒充成功结果

#### Scenario: 代码上下文请求失败

- **WHEN** Finding 详情已加载但补充代码上下文请求失败
- **THEN** 系统 SHALL 保留其余详情内容并在代码区域说明上下文不可用
- **AND** 系统 SHALL NOT 将局部失败升级为整个详情页失败
