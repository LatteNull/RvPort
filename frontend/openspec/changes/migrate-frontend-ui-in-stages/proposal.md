# 前端 UI 分阶段迁移：代码视图与执行记录

## Why

RvPort 前端的最终目标是完全移除 Ant Design（antd）。已有页面按模块逐步迁移。第一阶段从代码视图和执行记录入手，各场景按交互需求选择组件。后续在具体模块改造时确定替换方案和排期。

源码管理和迁移文件审阅已经在当前工作区共用 `PatchView`，Web IDE、执行记录和评估目录仍有独立实现。用户从补丁跳到文件时，行号、缩进、选中状态和键盘操作应当能对得上。

## What Changes

- 本期新增 UI 组件采用独立于 antd 的接口和样式，支持在仅加载 RvPort 主题的页面中运行。

- 使用 `@pierre/diffs` 展示可识别的文件差异，使用 `@pierre/trees` 浏览源码目录。先以真实数据形态建立隔离的交互样例，比较各项能力，再按页面任务选取默认功能。
- Pierre Diffs 负责查看和审查代码变更，Monaco Editor 负责实际编辑项目源码。Web IDE 切换到差异预览时读取当前草稿，返回编辑后继续修改同一份草稿。
- 交互式证据定位沿用只读 Monaco，任务脚本表单用 CodeMirror，静态代码块统一使用 Code Block，仅在需要语法高亮时加载 Shiki，运行日志用专用日志面板。
- AI 迁移与普通阶段共用 Trace 风格的执行动作行。折叠时展示操作及结果，展开后用 Code Block 展示单次命令或文件片段，用 Pierre Diffs 审查可识别的补丁。动作行和代码块沿用 RvPort 组件与主题。
- 将字号、行高、字体、制表符宽度、颜色和焦点样式统一到前端主题。切换同一文件的相关视图时，优先定位原来的文件和行。

## Capabilities

### Modified Capabilities

- `common-ui`：定义差异、源码目录、脚本编辑和静态代码块的共享展示规则。
- `source-management-workspace`：按服务端文件键和游标将父子提交的真实变更块映射到共享视图。
- `repair-run-workspace`：文件审阅使用共享差异及目录视图，Web IDE 使用同一差异组件比较整份文件。
- `knowledge-base-finding-detail`：原始 JSON 证据改用公共静态代码块，保留行号和有界滚动。
- `frontend-performance-optimization`：将按需加载和资源验证扩展到 Pierre 与静态高亮资源。

## Impact

变更范围为前端及其锁文件。评估目录保留服务端分页和问题联动，评估源码仍可选区，完整日志保留合并输出、stdout、stderr、分页和跟随。前端引入 Diffs、Trees 和按需加载的 Shiki。全部静态代码块迁移并通过验证后，移除 highlight.js 直接依赖及旧主题样式。后端接口、制品格式及提交权限沿用当前契约。
