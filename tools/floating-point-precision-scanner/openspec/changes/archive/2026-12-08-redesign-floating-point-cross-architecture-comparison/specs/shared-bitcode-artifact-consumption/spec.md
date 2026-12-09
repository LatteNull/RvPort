## ADDED Requirements

### Requirement: 双端 BC 必须独立验证角色和语义身份
cross_architecture SHALL 为每端独立校验 artifact manifest 版本、SHA-256、源码修订、编译配置、target/ABI、数据布局、producer/reader 及 capability。BC 缺失或失败不得裁剪对应端 AST 分母。扫描器 SHALL 继续只读消费终态不可变制品，生成、等待和修复制品由生产编排负责。

#### Scenario: 源端 BC 被作为目标输入
- **WHEN** target artifact 引用源端 x86 BC 或与目标配置不一致的 manifest
- **THEN** 身份校验拒绝该层输入，不能将源端 lowering 用于目标结论

#### Scenario: 双端 capability 不同
- **WHEN** 一端只有 source-preserving，另一端有 build-faithful
- **THEN** 每条比较结论按双方实际 capability 限定，缺失能力保持局部 unknown

#### Scenario: 目标部分构建失败
- **WHEN** target manifest 有失败成员而 source 和其他 target 成员可用
- **THEN** 分别记录失败覆盖，继续处理独立计算对，结果保留 partial 与稳定 frontier
