## ADDED Requirements

### Requirement: 源码发布事件必须刷新独立验证上下文
项目级 SSE SHALL 在修复发布、恢复、回滚和基线确认事务提交后提示刷新 validationContext、overview、readiness 和受影响 latest；事件和读取 MUST NOT 自动确认基线、创建验证任务或重放 Agent。

#### Scenario: 完整发布与同一基线确认
- **WHEN** 正式发布 B 或随后确认同一 B
- **THEN** 刷新 SHALL 分别得到 B 的验证目标、以及分析基线切换但验证身份不变；所有双语状态与身份一致

#### Scenario: 编辑与发布失败
- **WHEN** 仅领取租约或发布前失败取消
- **THEN** 刷新 SHALL 保留原已发布目标，只反映执行阻塞或租约释放，不捏造新候选

#### Scenario: 重连和旧事件晚到
- **WHEN** 事件重复、断线重连或旧任务完成事件晚于新提交
- **THEN** 权威读取 SHALL 按同一快照返回当前发布事实，旧事件不能回退验证目标或污染当前节点
