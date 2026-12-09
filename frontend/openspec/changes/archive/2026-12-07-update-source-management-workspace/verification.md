# 源码管理变更验证

## 前端

- 从 `frontend/` 执行 `openspec validate update-source-management-workspace --strict --no-interactive`。通过。
- 在隔离 Docker 容器内，对本次涉及的文件执行 Prettier 和 ESLint。通过。
- 在同一容器内执行 `pnpm typecheck`、`pnpm test src/pages/project-detail/StageDrawer/Assets src/api/project/assets.test.ts src/api/project/source-workspace.test.ts src/api/project.test.ts src/pages/project-detail/useProjectTaskEvents.test.tsx src/pages/project-detail/StageDrawer/ManualRepair/index.test.tsx --maxWorkers=2` 和 `pnpm build`。类型检查、122 项定向测试和生产构建通过。
- 首轮全量检查曾发现迁移运行页的导入排序和旧区域名称断言问题。复验时保留工作区中已有的导入排序和区域名称修正，并把重复提示的断言限定在对应的构建验证面板。迁移运行页的 21 项定向测试通过。
- 在最新前端快照的隔离 Docker 容器中依次执行 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test --maxWorkers=4` 和 `pnpm build`。全部通过，普通单元测试共 235 个文件、1621 项。前端主规范也通过 `openspec validate --specs --strict --no-interactive`，共 32 项。

## PR #32 契约对接

后端以 PR #32 的提交 `7a6808d`（合并预览 `6c6da49`）为对接基准。源码管理复用已授权项目范围内的固定提交对只读 diff，不改变接口响应及权限。相比 PR #32 原本只在修复代码框展示差异的产品范围，本 change 将查看入口扩展到源码管理抽屉。

在隔离验证副本的项目根执行以下命令。后端与 worker 使用临时 `linux/amd64` 覆盖，兼容后端的 x86_64 Agent 依赖；其余默认服务保持原 Compose 定义，使用独立网络、卷和本地端口。

```bash
docker compose --env-file .env.qa -f docker-compose.yml -f compose.qa.yml --parallel 1 build
docker compose --env-file .env.qa -f docker-compose.yml -f compose.qa.yml up -d --wait --wait-timeout 200
docker compose --env-file .env.qa -f docker-compose.yml -f compose.qa.yml ps
docker compose --env-file .env.qa -f docker-compose.yml -f compose.qa.yml logs --no-color --tail 60
docker compose --env-file .env.qa -f docker-compose.yml -f compose.qa.yml exec -T backend python3 - < smoke.py
```

完整构建和一次默认服务启动通过。检查了服务状态与启动日志。联调通过前端网关调用真实 API，验证了首次 ZIP 导入建立基线、第二次导入保留原活动源码并阻止扫描、提交历史分页、文件差异和精确旧/新行号、显式确认最新提交、历史差异保持固定，以及源码提交与基线变更事件回放。

本次未连接真实模型、远端 Git 或 SSH 环境。Git 同步表单、确认模式选择和确认失败重试由前端单元测试验证。按本次迁移约定不验收前端覆盖率。

## 2026-12-02 源码管理样式与交互复验

- 从 `frontend/` 执行 `openspec validate update-source-management-workspace --strict --no-interactive`。通过。
- 在隔离 Docker 容器中，对本轮改动执行 `pnpm exec prettier --check`。全前端 `pnpm lint`、`pnpm typecheck`、`pnpm test --maxWorkers=2` 和 `pnpm build` 通过。源码管理定向单测通过 26 项，全量通过 235 个文件、1633 项。前端覆盖率按本次迁移约定暂缓验收。
- 用隔离浏览器和模拟数据确认首次导入、Git 同步中、初始版本和有差异四种界面。用 45 个文件测试目录折叠、文件切换和代码预览的独立滚动。尺寸为 1280、1440、1920 和 960px，测试高度为 900px，差异工作区距抽屉底部 16px，抽屉主体未产生额外纵向滚动。
- 从仓库根目录使用隔离项目 `rvport-source-ui-20261202` 执行 `docker compose --parallel 1 build --build-arg NODEJS_MIRROR=https://nodejs.org/dist` 和 `docker compose up -d --wait --wait-timeout 300`。Compose 命令均指定项目名、临时 env 和覆盖文件。首次构建因 MinIO 的 Go 依赖下载 TLS 超时失败，重试后前端、后端和 MinIO 镜像构建通过。
- Compose 默认服务均已启动，六个带健康检查的服务健康，worker 启动日志正常。在后端容器内执行 Python 冒烟脚本，经前端网关验证首次 ZIP 导入、后续提交待确认、父提交差异和显式确认后恢复扫描资格。Git 同步的表单和状态通过单测和模拟浏览器检查。
- 本机验证日志和截图位于 `/private/tmp/rvport-source-ui-20261202/`。

### 首次导入宽度复验

- 在 1920px 的隔离浏览器预览中，首次 ZIP 表单、Git 表单及首次同步中均为 800px，已有版本工作区为 1440px。视口缩至 720px 时抽屉为 720px，表单无横向溢出。新增用例覆盖懒加载占位及已有固定源码的宽度。
- Docker 中通过改动文件格式检查、全量 lint、类型检查、34 项定向单测、235 个文件共 1634 项全量单测以及生产构建。严格 OpenSpec 校验通过。
- 使用上述独立 Compose 项目再次执行完整构建和一次 `up -d --wait`。默认服务均已启动，检查健康状态和日志后，ZIP 导入、父提交差异与新基线确认冒烟通过。复验日志为同一目录的 `frontend-compact.log`、`compose-compact-*.log`。

## 2026-12-07 归档复核

最新浏览器验收使用两个隔离项目。在 1680px 视口中，空项目首次导入页实测为 1040px，已导入 ZIP 的项目打开版本历史时为 1440px。在 1024px 视口中，版本工作区收至 1024px，正文无横向溢出，关闭后回到项目画布。12 月 2 日的 800px 是此前版本的实测值。本次未重新连接远端 Git 或单独复测 Git 同步中的宽度。

本轮验收记录中，Docker 内的 lint、类型检查、生产构建和 239 个测试文件中的 1700 项普通单测均通过。隔离 Compose 完成全量构建和一次默认服务启动。逐阶段结果见[工作流抽屉验收](../../../../docs/工作流抽屉验收.md)，本机原始记录见 `.migration-reports/workflow-drawers-2026-12-07/initial-paths.log` 和同目录的 `desktop.jsonl`。
