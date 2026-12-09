## ADDED Requirements

### Requirement: 双端选择和配对缓存必须具有完整依赖身份
cross_architecture SHALL 将分析模式、端角色、两端源码/头依赖、规范化配置、工具链、profile/build context、选择/配对语义版本、映射来源和所需 artifact 身份纳入相关缓存指纹。缓存只保留可校验的 canonical 中间事实，最终规则结果、accuracy 判定、suppression 与 summary 每次重新计算。

#### Scenario: 仅目标实现变化
- **WHEN** source 未变而 target 头文件、宏、配置或实现改变
- **THEN** 失效对应目标与配对缓存，不复用旧比较结果，源端独立有效缓存仍可命中

#### Scenario: 更换容差合同
- **WHEN** 双端事实不变但参考或允许误差改变
- **THEN** 重算精度判定与结果身份中的相关合同摘要，既有中间事实可复用

#### Scenario: 冷暖缓存和搬迁
- **WHEN** 相同输入在冷/热缓存及不同绝对授权根下运行
- **THEN** 配对、Finding、缺口、分母和语义摘要一致，角色相反的同路径条目不可串用
