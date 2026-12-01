## MODIFIED Requirements

### Requirement: 推荐必须依据当前有效主线且独立于阶段展示顺序
后端 SHALL 基于项目基础配置、源码管理、知识库扫描、结果评估和迁移修复的当前有效事实计算 overview 的 `workflow.recommendedStageId`，MUST NOT 通过展示数组首个 RUNNING、BLOCKED 或可执行元素确定推荐。推荐 SHALL 表达导航焦点，阶段执行遵守各自权限和 readiness；源码管理资格包含受管理基线稳定性。

#### Scenario: 结果评估与专项分析同时就绪
- **WHEN** 基线 READY、普通报告生成条件已满足且浮点精度、强弱内存序或依赖分析也可执行
- **THEN** 推荐 SHALL 为 report，任意调整 `workflow.stages` 顺序后结果 SHALL 相同
- **AND** 各分析的真实状态和 canStart SHALL 保持不变

#### Scenario: 支线正在运行
- **WHEN** 基线 READY、当前报告已就绪且支线分析或前置 x86 构建处于排队或运行状态
- **THEN** 推荐 SHALL 为 report，支线运行状态 SHALL 在其节点与任务中单独保留

#### Scenario: 项目尚无有效源码
- **WHEN** 项目基础配置有效但尚无活动源码、工作区尚未初始化或当前源码导入仍在执行
- **THEN** 推荐 SHALL 为 assets，不因环境缺失或支线任务抢占

#### Scenario: 已有源码但尚无报告输入
- **WHEN** 项目基础配置和活动源码有效、基线 READY 且不存在满足报告生成条件的有效输入
- **THEN** 推荐 SHALL 为 kb，并保留其实际可执行、运行或阻塞事实
- **AND** MUST NOT 绕过扫描自身语言、工具或配置校验，不新增 x86 硬前置

#### Scenario: 修复提交等待基线确认
- **WHEN** 项目基础配置有效且工作区为 BASELINE_PENDING、EDITING 或 RECOVERY_REQUIRED，即使仍有可读报告和运行中支线
- **THEN** 推荐 SHALL 为 assets，返回对应源码动作和原因，四类扫描与报告的 canStart SHALL 与统一门禁一致
- **AND** MUST NOT 伪造任务失败、构建成功、清单确认或新增 SKIPPED，后续构建验证和测试顺序不变
