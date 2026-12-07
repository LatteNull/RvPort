## MODIFIED Requirements

### Requirement: 迁移修复后重新提交源码

工作台 SHALL 将迁移修复回到源码管理的回流线放在推荐主线上方，并标注「重新提交源码」。导入方式 SHALL 遵循 `source-artifact-management`，候选发布和显式确认 SHALL 遵循 `source-management-workspace`。

#### Scenario: 修复后提交新的源码版本

- **WHEN** 用户选择画布回流线或手动修复中的「重新提交源码」
- **THEN** 工作台 SHALL 打开源码管理，沿用归档上传或 Git 同步的版本提交流程
- **AND** 打开源码管理 SHALL NOT 自动提交、确认源码或发起扫描
- **AND** 对已有工作区，提交成功 SHALL 显示待确认状态，知识库扫描 SHALL 依据服务端门禁，使用显式确认后的分析基线

#### Scenario: 画布缩放或节点状态刷新

- **WHEN** 用户缩放画布或节点展示状态变化
- **THEN** 回流线 SHALL 仍连到迁移修复和源码管理，标签 SHALL 避开卡片与折返点
- **AND** 回流标签 SHALL 位于连线上方并留出间距，分组入口与迁移修复节点 SHALL 共用一条纵轴
- **AND** 箭头 SHALL 使用独立于描边粗细的尺寸，以减少细线箭头在缩放后难辨认的问题
