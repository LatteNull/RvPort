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
