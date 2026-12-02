# 源架构草稿状态修复验证

2026-11-20 核对发现：`initialScanConfig` 包含 `sourceArch`，但 `useStageDraft` 的当前值比较对象未包含该字段，导致默认配置被误判为有未保存修改。

本次在比较对象中按初始配置的字段顺序补入 `sourceArch`，并补充默认配置未修改、仅切换 ARM64 后已修改、改回 x86 后未修改的回归测试。

## 实际验证

- Docker 前端生产构建通过：`docker build --target builder -t rvport-frontend-check:scan-draft-fix -f frontend/deploy/docker/Dockerfile frontend`。
- 独立 Docker 容器内执行 `pnpm test src/pages/project-detail/StageDrawer/KnowledgeBase/useKnowledgeBaseDrawer.test.tsx && pnpm typecheck && pnpm lint`，11 项测试通过，类型检查和 lint 通过，容器退出码 0。
- `git diff --check` 通过。
- 日志：`/tmp/rvport-scan-draft-build.log`、`/tmp/rvport-scan-draft-check.log`。

本次未执行完整单测或完整 Compose 重建，未更新默认部署，未提交或推送。当前运行的 Docker 前端仍为修复前版本；Vite 开发页可读取工作区修复。
