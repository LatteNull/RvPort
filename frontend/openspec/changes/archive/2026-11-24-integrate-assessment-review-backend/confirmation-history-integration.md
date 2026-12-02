# 第六步：确认清单与历史

2026-11-23。接入既有服务端确认、不可变快照及当前清单资格，不新增后端代码，不更新默认部署，不执行修复任务或 Git 提交。

## 当前行为

- 原底部按钮接入 `POST /api/reports/{reportId}/fix-list-confirmations`，先展示确认摘要，再提交打开弹窗时的 `expectedVersion` 和唯一幂等键；不是按当前筛选页推断资格。
- 全局 `draftSummary.pendingReviewCount > 0` 时禁用确认，服务端也进行独立阻断。没有待复核项时，零发现和全部排除都允许确认空清单。
- 明确区分未确认、需要重新确认、已确认非空和已确认无需修复。确认后修改仍可进行，但当前清单失效，必须重新确认。
- 确认和单条/批量复核、人工补充共用写入锁与原键重试。409 刷新草稿及资格，不自动覆盖新版本；响应丢失后仍用原版本、原键重放，避免重复快照。
- 当前版本、报告 ID 和 `currentFixList` 必须匹配；读取中、失败、写入中或结果未确认时不开放修复入口。确认按钮与修复入口使用不同组件 key，避免快速切换动作时旧确认处理器重新打开弹窗。
- 实时资格从报告 latest 的 `currentFixList` 读取，复核、人工补充和确认后刷新。原底栏位置保持；Workflow 抽屉可进入迁移修复，Step 模式沿用原有不显示该跳转按钮的行为。

## 历史与下游

- 历史报告列表保留返回前的分页；打开指定报告按 `reportId` 读取，成功记录使用强制只读问题浏览器，以 `reportId/itemId` 读取详情，不再经旧 migration-input ID 解析来源。运行中和失败记录显示所选报告任务日志。
- 确认记录、快照条目各自独立分页。选择确认 ID 后使用 `scope=ALL` 读取该次固定处置快照，保留四类扫描来源、人工条目、排除原因、原始/AI/人工依据、继承信息及无定位事实；不拿当前扫描或草稿内容替代确认快照。
- 快照的数据库下划线字段在共用展示层明确转换，报告草稿另标记为只读，确认快照显示当前是否仍可用于后续流程。下载链接携带 `confirmationId`，与原报告下载区分。
- 真实迁移修复页不再读取本地确认标记或 Mock 修复列表。先读取服务器 latest，再验证当前非空确认和 `availableForCurrentWorkflow`、确认 ID、草稿版本，才读取 `scope=TO_FIX`。空清单、未确认、失效、读取失败均阻断。
- 修复入口只展示有效确认快照，不显示补丁生成或执行按钮，不调用修复执行接口。旧本地演示暂保留为显式命名的 `ManualRepairPreview`，仅原演示测试引用；生产默认入口改为真实清单，后续清理留第七步。

## Docker 检查

编译、测试和依赖操作均在 Docker 内进行；检查容器不连接网络、使用 2 CPU 和 3 GiB 内存，挂载当前 `frontend/src`。

```sh
docker run --rm --cpus=2 --memory=3g --network none \
  -v /Users/dh/Desktop/ISCAS/RvPort/frontend/src:/app/src \
  -w /app rvport-frontend-check:scan-draft-fix sh -c '
  pnpm test \
    src/pages/project-detail/StageDrawer/AssessmentReport \
    src/pages/project-detail/StageDrawer/ManualRepair \
    src/pages/project-detail/assessmentConfirmation.test.ts \
    src/pages/project-detail/StageDrawer/components/ConfirmationSnapshot.test.tsx \
    src/api/project/assessment-review.test.ts &&
  pnpm typecheck && pnpm lint && pnpm build'
```

最终受影响模块 36 个文件、326 项普通单测通过；类型检查、lint、生产构建通过。构建仍提示部分 chunk 超过 500 kB。日志 `/tmp/rvport-step6-final-check.log`。历史页原有 5 项失败涉及已替换的旧入口，已按真实报告只读导航重写并通过，覆盖返回、分页、失败重试、运行中/失败日志以及关闭中请求完成不误回当前页。

本轮未重跑整个前端测试套件，不以模块成功声称整仓通过。前端覆盖率按当前约定暂不验收；后端未修改，不执行新的后端覆盖率统计。完整 Compose 构建及所有默认服务在独立项目的一次启动、健康和业务验收留第七步。

## 真实独立联调

仅使用独立项目 `rvport-assessment-step1-1120` 的后端、数据库和 `rvport-assessment-step1-1120-infra` 网络。临时 Vite/Chromium 为 `rvport-assessment-step6-browser`，使用当前源码并代理 `http://backend:8080`；未操作默认 8080、默认数据库或真实 SSH。

正常报告 `532a05d4-2cc0-426b-ae4c-d796edd9ae94` 和零发现报告来自第三步独立 API/worker 生成，分析前置和已有问题为显式夹具。本步在正常报告插入明确的待复核夹具，并按已有草稿失效规则增加版本、清空当前确认引用；只准备测试条件，不修改已确认快照或制品。调试重跑留下的夹具和历史确认仅在该独立测试报告保留。

真实浏览器九组验收通过：

1. 当前页筛选为待修复时，全局仍有待复核，底部不能确认；绕过前端直接请求得到 409 `REPORT_PENDING_REVIEW`。
2. 通过批量复核清理全局待复核后确认非空清单；分页读取的固定快照包含四类来源、人工和无定位项，HTML/JSON 可下载。
3. 从底栏进入真实修复页，仅消费当前有效非空确认，不开放修复执行。
4. 确认后排除一项，latest 变为 `NEEDS_CONFIRMATION`，入口立即失效；原快照条目完全相同，HTML/JSON 下载内容的 SHA-256 均不变。
5. 直接打开失效项目的修复路由同样被阻断，不使用本地演示确认标记绕过。
6. 重新确认时模拟后端成功而响应丢失，原版本、原幂等键重放只增加一次确认。
7. 从历史报告打开特定草稿版本的确认快照，确认相关写入与人工新增操作不出现；1280、1440、1920 宽度截图导出。
8. 全部排除仍可保存 `CONFIRMED_EMPTY`，审阅总数非零，修复入口不消费空清单。
9. 原零发现报告可确认空清单，审阅总数为零，与未确认状态明确区分。

最终捕获的页面异常为空；人工查看有效修复入口及历史截图。浏览器启动曾遇到 Alpine 官方软件源 TLS 失败，重试恢复；该失败不算业务验收成功。测试过程中还修复了确认/修复按钮复用旧处理器的问题，修复后整条真实流程重新通过。脚本用键盘选择状态筛选，并按可访问名称定位搜索输入框，不靠强制点击绕过禁用状态。

证据位于根私有 `.migration-reports/assessment-step6-20261123/`，包含当前脚本、待复核 SQL、检查日志、结果 JSON、固定制品内容摘要和截图。临时浏览器在验收结束后清理，独立后台服务与数据卷保留。

下一步为第七步清理与整体验收；本 change 暂不归档，不提交、推送。
