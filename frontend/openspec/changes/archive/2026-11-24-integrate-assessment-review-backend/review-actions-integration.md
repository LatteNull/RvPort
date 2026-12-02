# 第四步：单条与批量复核联调

2026-11-23。第四步接入当前真实复核接口；后端源码、默认部署及默认数据库未修改，不执行提交、推送或归档。

## 行为与契约

- 使用 `PATCH /api/reports/{reportId}/review-items`，每次携带当前 `expectedVersion`、唯一 `Idempotency-Key` 和明确条目 ID；一次最多 500 项，不按当前过滤条件隐式操作全部结果。
- 列表保留跨页勾选，可选择本页、逐条取消或清空。成功和冲突后清空勾选；换筛选或翻页仍保留选择，报告切换由报告 ID 的组件 key 重置。
- 右侧当前问题支持设为待修复、排除、修改排除原因；已排除项支持恢复。批量支持同样三类动作。排除原因去掉首尾空白后必填、最多 4000 字；批量使用同一原因。
- RESTORE 由服务端恢复排除前状态，可能是待复核或待修复，不在前端强制改成待复核。
- 按服务端 `writable`、`contextValid` 和详情/列表版本约束写入；加载、写入中、结果未确认时锁定操作，避免重复点击。确认清单仍属于第六步，底部位置保持且按钮禁用；人工补充仍属于第五步。
- 写后先取消旧读取，解除分页版本钉住，读取最新列表，再刷新详情、目录和全局状态；源码标记按新草稿版本重读。不会自动请求旧分页而制造无意义的 409。
- 409 后读取最新草稿及资格并提示用户重新核对，不自动重放冲突动作。不确定的网络/超时/5xx 结果只能使用原请求体、原幂等键重试，阻止发起另一写入；成功重放后读取最新草稿，不能把旧幂等响应摘要当成当前版本。
- 审计按需调用详情 `include=history`，独立 10 条分页；显示动作、前后状态、操作人、时间和可展开原始变更详情，提供失败重试及空记录说明。

## Docker 验证

所有测试、格式化和构建在独立容器中执行；宿主机只编辑及导出证据。检查镜像为 `rvport-frontend-check:scan-draft-fix`，源码绑定当前 `frontend/src`，网络禁用、2 CPU、3 GiB 内存。

```sh
docker run --rm --cpus=2 --memory=3g --network none \
  -v /Users/dh/Desktop/ISCAS/RvPort/frontend/src:/app/src \
  -w /app rvport-frontend-check:scan-draft-fix sh -c '
  pnpm test \
    src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentReviewActions.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentReviewBrowser.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentReviewBrowser.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/ReviewItemHistory.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentGenerationPanel.test.tsx &&
  pnpm typecheck && pnpm lint && pnpm build'
```

5 个文件、53 项普通单测通过，类型检查、lint、生产构建通过；构建仍有部分 chunk 超过 500 kB 的提示。日志 `/tmp/rvport-step4-final-check.log`。测试覆盖正常动作、重复 ID 去重、1–500 项边界、空白/4000 字原因、只读和缺版本、快速重复提交、网络/408/503 原键重试、400/403 拒绝、409 刷新不重放、写成功但读取失败，以及跨页勾选、字段排序、审计懒加载/分页/重试和写后版本解除。

本轮未重跑全量前端普通单测；第三步记录的 5 项历史页既有失败仍保留，不宣称整仓验收通过。前端覆盖率按当前约定暂不验收。后端未修改，未执行后端覆盖率统计。完整 Compose 构建、全部默认服务一次启动及整体验收仍为第七步，不能用此前结果代替。

## 真实接口与浏览器证据

仅使用独立项目 `rvport-assessment-step1-1120` 的后端、数据库和 `rvport-assessment-step1-1120-infra` 网络；默认 8080 与默认数据库未操作。临时 Vite/Chromium 容器 `rvport-assessment-step4-browser` 使用本轮源码，代理 `http://backend:8080`。浏览器依赖临时安装在容器内，没有给工程增加依赖。

复用第三步已生成的独立报告 `532a05d4-2cc0-426b-ae4c-d796edd9ae94`，其问题条目是明确的 SQL 夹具；本次追加 6 条显式夹具使总数达到 12，跨两页选择验收。夹具不代表真实扫描或真实 AI 结果。原第 1 页和第 2 页各选一项，真实提交并读取服务端验证持久化。

已验收：

1. 跨页设为待修复、跨页批量排除、跨页批量恢复各自原状态；单条原因校验、排除、恢复、重载后仍持久化及审计。
2. 另一客户端先更新草稿，页面用旧版本提交得到真实 409，自动刷新后由用户显式重新提交。
3. 浏览器将成功的 PATCH 响应丢弃，再用原键原体重试；审计只新增一次。期间另一个客户端继续写入，旧幂等摘要重放后仍读取最新全局统计。
4. 临时将独立夹具报告 `writable` 设为 false：页面禁用写操作，直接请求得到 409 `REPORT_READ_ONLY`；验收后已恢复该行原有 true 值。
5. 1280、1440、1920 宽度截图，未捕获页面运行异常，人工查看 1440 截图。冲突和模拟网络失败提示是验收主动触发，不是未处理页面异常。
6. 补充真实 HTTP 校验：空白原因 400 `REPORT_REVIEW_ACTION_INVALID`、旧版本 409 `REPORT_DRAFT_CONFLICT`、同键同体重放版本不增加、同键异体 409 `IDEMPOTENCY_KEY_REUSED`；另选待复核项排除后恢复，最终仍为待复核且排除原因清空。

证据导出到根目录私有 `.migration-reports/assessment-step4-20261123/`，包括当前脚本、测试日志、API 结果、截图和跨页 SQL 夹具。联调写入保留在该独立测试报告，未修改真实业务报告。使用的临时浏览器在验收后删除，独立后端服务与数据卷保留。

下一步为第五步人工补充：固定源码选区、hash、行列范围、描述与修复原因及其失败路径；本步未提前接入。
