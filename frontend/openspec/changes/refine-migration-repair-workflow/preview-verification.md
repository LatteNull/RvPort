# 迁移修复 Mock 体验验证

日期：2026-11-19。用户同意先使用现有样例清单、源码和补丁完成三段体验。

## 行为与数据边界

准备阶段展示已确认的样例范围，模型配置缺失时不能开始。开始后进入无对话输入框的活动流，按步骤展示本地模拟的输入检查、文件读取、处理和结果整理。只在完成后展示结果与现有只读差异。运行期间没有回退或构建入口。停止确认后记录保留，可继续；重新加载未完成的本地执行会显示暂停，不声称服务端在后台继续执行。

任务上下文包含用户、项目及清单内容签名；结果回退状态同样按用户和项目隔离。真实源码／报告版本尚无契约，因此该签名仅用于本地隔离，不冒充服务端版本。模型选择与 Agent Runtime 仍是已有浏览器预览配置，不调用模型、不写回源码、不执行实际检查或构建。

## 自动验证

独立容器 `rvport-frontend-model-layout-test:local`，CPU 2、内存 4GB，挂载当前 `src/`，日志导出至 `/tmp/rvport-repair-acceptance/`。

- `pnpm exec vitest run src/pages/project-detail/StageDrawer/ManualRepair`：最终 5 个测试文件、13 项通过，日志 `tests.log`。
- `pnpm exec eslint --fix src/pages/project-detail/StageDrawer/ManualRepair`：通过，日志 `lint.log`；检查范围是阶段目录，不是全仓 lint。
- `pnpm typecheck`：通过，日志 `typecheck.log`。
- `pnpm build`：通过，日志 `build.log`；保留已有大 chunk 警告。

测试覆盖配置门禁、三段切换、无输入框、防重复开始、运行中隐藏构建入口、停止／继续、重新加载后暂停、上下文隔离、损坏存储、原有文件搜索和回退恢复。

## 浏览器检查

专用会话和仅本机监听的临时 Vite 容器直接加载实际 Drawer 与差异编辑器，不请求后端或真实 SSH。检查 1600 下范围／过程／结果，1024 下结果布局，1200 下开始和停止提示。截图：`ready-1600.png`、`running-1600.png`、`result-1600.png`、`result-1024.png`。

实际点击开始后活动流可见，完成后文件差异与构建入口出现。停止对话框可正常打开；一次浏览器确认操作前任务已完成，对话框随运行态结束关闭，没有误显示为已停止。停止后的保留与继续由组件测试验证，不能把这次浏览器操作记为实际停止成功。

## 尚未执行

未执行全量前端测试、全仓 lint、完整 Compose 构建／健康启动或后端联调。没有新增真实 Agent、服务端流、失败重试、修复版本、在线编辑、历史或导出能力。完整后端目标继续留在活动 change，当前不归档。

## UI 完善复验（2026-11-19）

新增 `RepairExecutionView` 和 `RepairStageIndicator`，重新组织范围／执行／结果布局，首文件默认展开，当前活动突出显示，结果工具栏合并，修复文件图标挤占名称的问题。通过真实隔离 Drawer 查看 1600 下三阶段，1200 与 1024 下结果页；1024 下实测文档宽度等于视口宽度。最终截图为 `ui-ready-1600.png`、`ui-running-1600.png`、`ui-result-final-1200.png`、`ui-result-final-1024.png`，位于 `/tmp/rvport-repair-acceptance/`。

最终 `pnpm exec vitest run src/pages/project-detail/StageDrawer/ManualRepair`：13 项通过。`pnpm exec eslint src/pages/project-detail/StageDrawer/ManualRepair`、`pnpm typecheck`、`pnpm build` 均通过；日志为同目录 `ui-tests.log`、`ui-lint.log`、`ui-typecheck.log`、`ui-build.log`。本轮未运行全量前端测试或 Compose 验收，不声称后端执行已接入。
