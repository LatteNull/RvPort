# 结果评估收尾验收记录

日期：2026-11-19。范围：保留 Mock 数据的前端交互，不修改后端。

## 已完成

`AssessmentWorkspace.tsx` 提交入口和确认按钮在待复核数大于零时禁用；确认回调重新判断待复核数，避免旧弹窗绕过校验。保留零项确认与草稿变化后重新确认流程。

## Docker 前端验证

基础命令：`docker run --rm --cpus=2 --memory=4g -v /Users/dh/Desktop/ISCAS/RvPort/frontend/src:/app/src -v /tmp/rvport-assessment-acceptance:/reports rvport-frontend-model-layout-test:local sh -c '<下列命令>'`。镜像仅提供工具与依赖，源码通过当前 src 挂载执行；没有连接数据库或 SSH。

- `pnpm exec vitest run src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentWorkspace.test.tsx src/pages/project-detail/StageDrawer/AssessmentReport/components/ReportInputReview.test.tsx`：最终 28 项通过，日志 `final-targeted-tests.log`。
- `pnpm lint`：通过，日志 `final-lint.log`。
- `pnpm typecheck`：通过，日志 `final-typecheck.log`。
- `pnpm build`：通过，有大 chunk 警告，日志 `final-build.log`。
- `pnpm test`：已运行，1375 通过、24 失败，日志 `all-tests.log`。该全量运行早于最后两项新增组件测试及测试类型修正；最终组件测试和类型检查已单独重新执行，不将历史全量结果当作最新源码全量通过证据。

失败文件：`src/api/project.test.ts`，报告目录下 `index.test.tsx`、`history.test.tsx`、`view-state.test.tsx`。旧测试期望真实领域接口或模块导航，当前报告入口使用样例工作台并关闭 current 查询；还存在知识库与报告 API 参数预期差异。需要先明确真实路径与 Mock 路径的边界，再同步测试，不能删除断言或恢复下线功能来通过门禁。

## 浏览器组件检查

临时 Vite 容器仅监听 `127.0.0.1:5189`，临时入口和配置在日志目录内，直接挂载当前组件及实际编辑器。入口没有业务接口调用。以专用 agent-browser 会话检查生成、列表展开、待复核排除、确认弹窗和完成确认。

检查桌面宽度 1024、1200、1600，记录 `entry-*.png`、`report-*.png`、`review-1200.png`。三栏标题测得一致为 64px，1024 和 1600 下文档宽度等于视口宽度。1024 下复核面板位于源码区下方，保持可阅读。尚未完成真实应用抽屉与登录路由验收、编辑器选区的浏览器键盘操作及完整长内容焦点检查，任务 5.2 保留未完成。

## Compose 验收阻碍

从仓库根执行：

```sh
docker compose --env-file /tmp/rvport-assessment-acceptance/compose.env -f docker-compose.yml -p rvport-assessment-acceptance build --parallel=false
```

测试配置使用独立镜像前缀、项目名、端口和测试主密钥，不读取真实 .env。构建失败在后端镜像 x64 Node 执行：`rosetta error: failed to open elf at /lib64/ld-linux-x86-64.so.2`。见 `compose-build.log`。未运行 `up -d --wait`，也未以旧镜像规避构建验证。

## 结论

本轮清单确认缺陷和针对性回归已完成。全量测试与 Compose 验收未通过，浏览器检查仅覆盖隔离组件入口。用户随后明确确认这两类问题留待真实数据接入处理，不加入本轮；本轮验收边界相应调整，但失败记录不改写为通过。剩余本轮专项检查以 tasks.md 为准，变更未自动归档。

## 补齐与归档结论（2026-11-19）

本轮剩余分页、定位、源码选区及焦点验收完成。通过浏览器实际键盘选区、表单填写、Tab 焦点与长内容保存，修复发现的 view zone 辅助功能隐藏与表单点击干扰问题。最终 33 项相关测试、全量前端 lint、类型检查和构建通过，日志以 `archive-*.log` 为最终记录。实际保存的长内容截图为 `long-manual-review-final.png`，先前 `long-manual-review.png` 是修复前排查截图，不能作为保存成功证据。

按用户确认，真实 API／导航测试失败和 Compose 架构问题归入后续实际数据接入工作，不阻塞本轮；失败记录原样保留。本轮 Mock 工作台已具备归档条件。
