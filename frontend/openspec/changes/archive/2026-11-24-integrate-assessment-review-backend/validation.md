# 第七步清理与整体验收（2026-11-23 执行，2026-11-24 收尾）

完整命令、结果、夹具范围及未交付边界见 [清理与整体验收](cleanup-acceptance.md)。当前源码前端 223 文件、1459 项普通单测全部通过，lint、类型检查、生产构建通过；根 Compose 完整构建及独立七服务一次启动通过，代表性业务流程重新验证通过。未修改后端源码、默认部署或默认数据库，未提交、推送。下方保留各历史时点记录，不能当作本次未执行检查的替代。

# 第六步确认清单与历史联调（2026-11-23）

任务 6.1/6.2 已完成，完整命令及边界见 [确认清单与历史联调](confirmation-history-integration.md)。受影响模块在 Docker 中 36 个文件、326 项普通单测通过；类型检查、lint、生产构建通过。真实独立后端与浏览器九组验收通过，包含全局待复核阻断、非空与两类空清单、不可变快照及下载、确认后失效、原键重试、历史只读和真实修复入口门禁；页面异常为空。证据在根 `.migration-reports/assessment-step6-20261123/`。

原历史页 5 项既有失败涉及已替换的旧入口，本步已按新只读历史导航修正并通过；不代表整个前端套件已重跑或通过。前端覆盖率按约定暂不验收，完整 Compose 留第七步。后端源码与默认部署未修改，修复执行未接入，不提交或推送。下一步为第七步清理和整体验收。

# 第五步人工补充联调（2026-11-23，历史时点）

任务 5.1/5.2 已完成，完整命令和边界见 [固定源码人工补充联调](manual-items-integration.md)。Docker 定向普通单测 8 个文件、100 项通过；类型检查、lint、生产构建通过。真实浏览器通过分段选区、绝对行号、后端片段保存、审计、hash 冲突保留文字、POST 原键重试、不可读/空文件和重载恢复；最终页面异常为空。另有 11 个真实 HTTP 边界检查通过。私有证据位于根 `.migration-reports/assessment-step5-20261123/`。

未修改后端、默认数据库或默认部署，未提交、推送。全量单测未重跑，历史页既有 5 项失败仍保留，前端覆盖率按约定暂不验收，完整 Compose 仍留第七步。下一步为第六步确认清单与历史。

# 第四步复核写入联调（2026-11-23，历史时点）

任务 4.1/4.2 已完成，详细命令与边界见 [单条与批量复核联调](review-actions-integration.md)。Docker 定向普通单测 5 个文件、53 项通过；类型检查、lint、生产构建和 OpenSpec 严格校验通过。测试说明调整后再次执行组件 22 项及 lint，通过。独立后端与 Chromium 已验证跨页三类动作、原因校验、审计、持久化恢复、真实并发 409、响应丢失的同键重试及只读门禁。证据位于根 `.migration-reports/assessment-step4-20261123/`。

未重跑全量前端单测，以下第三步的历史页 5 项既有失败仍保留。前端覆盖率按约定暂不验收；后端未修改，完整 Compose 留第七步。临时浏览器已清理，默认部署未变，未提交或推送。下一步为第五步人工补充。

# 第三步读取功能联调（2026-11-23，历史时点）

后续截图反馈的页头压缩、依据排版和懒加载目录树调整见 [浏览排版调整](review-browser-layout.md)。该调整 Docker 定向 25 项通过，类型检查、lint、生产构建通过；未再重跑本节先前的完整单测。

任务 3.1/3.2 的实现、接口边界、隔离夹具和可复用命令见 [问题列表与源码浏览联调](review-browser-integration.md)。该时点下一步为第四步复核写入；当前进度见本页顶部，本 change 不归档。

- 当前源码在 Docker 定向普通单测 5 个文件、33 项通过；`pnpm typecheck`、`pnpm lint`、`pnpm build` 通过。最终日志：`/tmp/rvport-assessment-step3-final-check.log`。
- 最终完整普通单测 233 个文件、1465 项，1460 通过、5 失败；失败全部位于此前已记录且在回退点复现的 `AssessmentReport/history.test.tsx`，整仓门禁仍未通过。第三步新增 hook 的 6 项在此次全量中全部通过。日志：`/tmp/rvport-assessment-step3-full-final.log`。此前首轮在运行期间加入关闭查询保护，读取到新测试与旧 hook，出现额外 1 项失败；该混合时点结果保留为 `full-initial-mixed-source.log`，最终固定源码重跑已消除该额外失败。
- 独立 API/worker 生成普通及零发现报告阶段 13 个检查点通过；随后真实 HTTP 读取阶段 14 个检查点通过。扫描前置和多来源问题是显式隔离夹具，不作为真实扫描、真实 SSH 或模型执行的证据。
- 独立 Chromium 检查真实分页、搜索、1100 行定位、目录导航、人工/无定位条目、二进制/零发现/空文件。1280、1440、1920 宽度源码区域无横向溢出，页面异常和报告写请求均为零。临时浏览器容器已删除，独立后台服务及所有数据卷保留。
- OpenSpec 严格校验通过。源码及记录未提交或推送；默认 Docker 部署未更新。工作区原有后端、Docker、模型配置和事件连接修改保留，本轮没有新增后端修改。
- 前端覆盖率按当前约定暂不验收；后端未修改，未执行新的后端单测或覆盖率。完整 Compose 构建、全部默认服务在独立项目的一次启动及整体验收仍留到第七步，不能用本次模块验证替代。

私有原始响应、SQL、探测脚本、日志和截图位于根 `.migration-reports/assessment-step3-20261123/`。以下章节为此前时点的验证记录。

---

# 补充：默认本地环境 AI 增强已成功（2026-11-20）

用户指出已有成功执行记录后，本次只读核对默认本地数据库中的现有记录，未执行生成、未修改部署数据，也不将其描述为新的隔离测试。

- 项目：测试项目 02（9115fd53-2e56-4567-9179-d2226a4a645a）。
- 报告：03008502-a043-4795-8a6c-6afe3d7b6ded，创建于北京时间 2026-11-20 17:18:56。
- 报告模式 AI_ENHANCED，报告与任务状态均为 SUCCEEDED，publishState=CURRENT，任务无错误码。
- aiSummary：execution=COMPLETED、expected=8、valid=8、skippedInheritedExcluded=0；数据库中实际 AI 复核结果 8 条、草稿条目 8 条。不是零输入 NOT_REQUIRED 或只生成普通报告。

结合此前独立环境已完成的未配置/失效阻断及前端接入验证，补齐任务 2.3 的实际 AI 成功证据，第一、二步标为完成。此前独立栈的沙箱能力失败和 worker 重启问题仍保留记录，不能由这一条成功记录推断其已修复。完整前端单测的 5 项历史页失败也未因此消失，整体 change 仍待后续步骤验收，不归档。

---

以下为此前各时点的验证快照；其中 AI 成功路径“未验收”已由上述新记录补充。

# 联调期间的生成入口视觉调整（2026-11-20）

按用户当前浏览器截图反馈，调整真实生成入口的布局和文案：来源列表采用紧凑行与简短状态，生成方式使用纵向选项，底部将就绪原因、刷新和生成收拢到同一操作区。新增独立 `AssessmentGenerationPanel.module.scss`，避免影响原预览工作台的共享 `.entry` 规则；请求、幂等、任务状态及后端源码未改。

- Docker 定向普通单测：`pnpm test src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentGenerationPanel.test.tsx src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentGeneration.test.tsx`，19 项通过；涵盖未就绪、成功且零发现、AI 配置与刷新恢复等状态。
- Docker 内 `pnpm typecheck && pnpm lint && pnpm build` 通过。首次新增测试发现刷新图标干扰按钮无障碍名称，装饰图标设置 aria-hidden 后复验通过。日志 `/tmp/rvport-assessment-entry-style-check.log`。
- 在独立 Docker 浏览器中使用当前源码启动临时 Vite，仅代理独立测试 backend。通过真实登录 API 创建专用视觉验收项目，未连接默认部署数据库或真实 SSH。
- Chromium 实际检查 1280、1440、1920 三档桌面宽度：入口无横向溢出、未就绪时生成禁用、页面无运行错误。普通/AI 选项键盘切换通过；按 prefers-reduced-motion 检查截图。已人工查看 1440 宽度的区域截图。
- 截图及尺寸结果：根 `.migration-reports/assessment-entry-style-20261120/` 下的 entry-1280.png、entry-1440.png、entry-1920.png、entry-ai-1920.png、entry-content-1440.png 和 visual-results.json。浏览器依赖、预览和截图全部在临时容器内运行，未给仓库添加依赖或永久测试设施。
- 本次未重跑完整普通单测或完整 Compose；此前整仓仍有 5 项已记录的历史页失败。覆盖率按前端当前约定暂不验收。未更新默认 Docker、未提交或推送；本机 5173 可直接读取当前样式修改。

---

以下为此前接入阶段的记录，其“未修改 SCSS”等描述仅对应当时的实现快照。

# 第二步联调记录（2026-11-20）

标准生成、零发现、恢复读取、重新生成基线、真实失败保留和 Context 失效已完成联调；详细命令、夹具边界和结果见 [报告生成与恢复联调](generation-integration.md)。AI 成功执行受环境沙箱能力阻断，2.3 保持未完成，本 change 不归档。

本轮结果：

- 最终 Docker 定向普通单测 5 个文件、100 项通过；typecheck、lint、生产构建通过。日志 `/tmp/rvport-assessment-step2-final-check.log`。
- Docker 完整普通单测 229 个文件、1429 项，1424 通过、5 失败，仍为已在回退点复现的 `AssessmentReport/history.test.tsx`。全量后新增报告事件回归、补充沙箱失败的中文恢复提示及其测试，并清理一处 Context 事件判断，已定向复验，未再次全量运行；不宣称全量门禁通过。日志 `/tmp/rvport-assessment-step2-full-tests.log`。
- Docker 的前端渲染组件通过真实 HTTP 登录独立实例、恢复零发现报告并重新生成，真实 worker 产出新报告后页面下载引用更新，1 项通过；没有模拟后端响应。此项为 jsdom 渲染层联调，未做浏览器截图或桌面宽度视觉验收。日志 `/tmp/rvport-assessment-step2-live-http-ui.log`。
- HTTP 成功观测阶段共记录 41 个检查点；构建/扫描前置为独立库夹具，报告由真实 API/队列/worker 生成；无真实 SSH 或外部模型请求。AI 真实执行失败单独记录，不当作成功验收。
- 独立 worker 重启的自动恢复遇到领取/注册问题，消息进 DLQ 而任务仍 QUEUED；确认注册后人工重投同一测试消息才恢复。证据已保留，不能宣称自动恢复边界完全通过。
- 个人模型配置保存和失效门槛验证通过，但真实 AI 任务报 REPORT_AI_SANDBOX_UNAVAILABLE，Landlock 查询 errno=38。未放宽或绕过沙箱；后端差异记入 [交接清单](backend-handoff.md)。
- 后端源码与所有 SCSS 文件均无本轮修改。默认 API 仍运行原镜像并健康，独立 API 健康、worker 运行；默认 Docker 前端未更新。没有提交或推送。

所有关键日志、脚本和原始响应副本位于根 `.migration-reports/assessment-step2-20261120/`，不进入公开源码。前端覆盖率按当前约定暂不验收；后端未修改，未执行新的后端单测或覆盖率。完整 Compose 构建及全部默认服务启动验收留到第七步。

---

以下为第一步及更早记录，不作为本轮新增实现的验收证据。

# 第一步联调记录（2026-11-20）

当前进展：第一步接口核对与独立基础层已完成；页面仍为现有 Mock 工作台，未改后端、未更新默认 Docker、未提交或推送。接口逐项对照、真实探测与待验证范围见 [接口对照](contract-matrix.md)，已确认后端差异见 [后端交接清单](backend-handoff.md)。

## 本步实际命令与证据

所有构建和测试均在 Docker 中执行，未连接默认部署数据库或真实 SSH；容器限制 CPU 和内存。宿主机只编辑文件、调用 Docker 及读取报告。

1. 后端当前源码打包（未执行后端单测，不作为覆盖率证据）：

   ```sh
   docker build --platform linux/amd64 --target build \
     --build-arg MAVEN_OPTS=-Xmx1536m \
     -t rvport-assessment-step1-backend-build -f backend/Dockerfile .
   docker build --platform linux/amd64 \
     -t rvport-assessment-step1-backend:local \
     -f /tmp/rvport-assessment-step1.Dockerfile /tmp
   ```

   两次构建通过。第二个临时 Dockerfile 以当前本地运行工具链为基底，仅复制第一个镜像当前源码构建的 JAR；默认 backend:local 标签不变。日志：`/tmp/rvport-assessment-step1-backend-build.log`、`/tmp/rvport-assessment-step1-runtime-build.log`。

2. 独立后端栈（本步启动六个后端及基础服务，不等于第七步全部默认服务的完整 Compose 验收）：

   ```sh
   docker network create rvport-assessment-step1-1120-infra
   docker compose --env-file /tmp/rvport-assessment-step1.env \
     -f docker-compose.yml -f /tmp/rvport-assessment-step1.override.yml \
     up -d --wait postgres rabbitmq redis minio backend backend-worker
   ```

   成功启动；API 端口 38080，专用网络及五个新卷均带独立项目名前缀。基础服务和 API 健康，worker 已启动（无 Docker healthcheck）。首次启动因 external 网络尚不存在退出，创建该专用网络后重试通过。日志：`/tmp/rvport-assessment-step1-up.log`。环境文件含新生成的独立凭据，权限 600，不公开其内容。

3. 真实 HTTP 探测：在独立网络的 Python 容器运行 `/tmp/rvport-assessment-step1-probe.py bootstrap`，向独立 postgres 用 `psql -v ON_ERROR_STOP=1` 导入本次脚本生成的 `fixture.sql`，再运行 `verify` 和 `extra`。三阶段分别记录 11、26、7 个检查点，共 44 个。脚本把已确认差异（例如非法旧字段返回 500）作为实际观测记录，不表示这些差异已修复。源码 ZIP 上传、CSRF、登录、无来源读取是真实业务接口；报告读写部分使用显式报告夹具，不代替正常生成验收。

   完整可重用调用（将 PHASE 替换为 bootstrap、verify 或 extra；bootstrap 后先导入其 fixture.sql）：

   ```sh
   docker run --rm --platform linux/amd64 --cpus=1 --memory=512m \
     --network rvport-assessment-step1-1120-infra \
     -e COMPOSE_PROJECT_NAME=rvport-assessment-step1-1120 \
     -v /tmp/rvport-assessment-step1-probe.py:/probe.py:ro \
     -v "$PWD/.migration-reports/assessment-step1-20261120:/evidence" \
     --entrypoint python3 rvport-assessment-step1-backend:local /probe.py PHASE
   docker exec -i rvport-assessment-step1-1120-postgres-1 \
     psql -U rvport -d rvport -v ON_ERROR_STOP=1 \
     < .migration-reports/assessment-step1-20261120/fixture.sql
   ```

   日志：`/tmp/rvport-assessment-step1-http-bootstrap.log`、`/tmp/rvport-assessment-step1-fixture.log`、`/tmp/rvport-assessment-step1-http-verify.log`、`/tmp/rvport-assessment-step1-http-extra.log`；原始响应及探测脚本副本在 `.migration-reports/assessment-step1-20261120/`。

4. 前端：在 `rvport-frontend-check:scan-draft-fix` 构建环境挂载当前 `frontend/src`（本步依赖及构建配置未变化），以 `--cpus=2 --memory=3g --network none` 执行以下命令：

   - `pnpm test src/api/project/assessment-review.test.ts src/pages/project-detail/assessmentReviewQueryKeys.test.ts src/api/request.test.ts src/api/project/assessment-report.test.ts src/pages/project-detail/StageDrawer/AssessmentReport/index.test.tsx`：52 项通过。
   - `pnpm typecheck && pnpm lint && pnpm build`：通过；生产构建有既有包体大小提示。首次 lint 因类型导入排序失败，Docker 内 eslint 修正后重验通过。
   - 补充真实扁平错误结构断言后，`pnpm test src/api/project/assessment-review.test.ts src/pages/project-detail/assessmentReviewQueryKeys.test.ts`：27 项通过，随后 typecheck、lint 通过。生产源码未在已通过构建后继续改动。
   - 完整普通单测 `pnpm test`：227 个文件、1412 项，1407 通过、5 失败；失败均位于现有 `AssessmentReport/history.test.tsx`，已在回退点复现，详见下节。整仓普通单测门禁尚未通过。

   日志：`/tmp/rvport-assessment-step1-frontend-check.log`、`/tmp/rvport-assessment-step1-final-check.log`、`/tmp/rvport-assessment-step1-frontend-full-tests.log`。前端覆盖率按当前约定暂不验收；后端无源码修改，未运行后端单测或覆盖率。

## 既有前端历史测试差距

完整单测发现 `AssessmentReport/history.test.tsx` 6 项中 5 项失败。另将回退点 `2a89d86` 的完整 frontend/src 通过 `git archive` 导出，在无挂载当前源码的独立 Docker 容器重跑同一文件，仍是 5 失败、1 通过。日志：`/tmp/rvport-assessment-step1-baseline-history.log`。失败用例等待旧当前报告概览的“2 处”数据，但当前入口为已恢复的 Mock 工作台；本轮未切换入口或修改这些测试。此差距留在后续历史接入及最终验收中解决，不通过删除测试或改变界面来掩盖。

## 文档与工作区检查

- Docker 内执行 `node /opt/openspec/bin/openspec.js validate integrate-assessment-review-backend --strict`，通过；日志 `/tmp/rvport-assessment-step1-openspec.log`。
- `git diff --check` 及本 change 文档相对链接检查通过。
- `git diff -- backend` 为空；本轮修改仅位于 frontend。没有提交或推送，默认 API 仍使用原镜像 `94ddb1a…` 并健康，独立 API 与 worker 使用本次重编译镜像。
- 本轮关键构建、测试和 HTTP 日志副本另存根目录 `.migration-reports/assessment-step1-20261120/`，该目录不进入公开源码。

## 本步边界与下一步

本步未验证真实扫描来源的正常/零发现生成、AI 外部模型运行、任务失败保留和生成任务终态；未执行浏览器交互验收、完整 Compose 构建及七服务验收，这些分别属于后续生成阶段和最终验收。报告夹具的确认与冲突证据仅证明接口及字段可用，不能提前勾选第四至六步的页面联调任务。

下一步从第二步的标准报告生成和恢复开始，沿用现有工作台与样式；先配置独立有效来源，使用服务端 Context、mode、selectionToken 和幂等键，不再发送旧 useAiEnhancement 字段。两个后端差异留待用户转交，当前不修改后端。

---

以下为之前的计划与历史记录，不代表本轮验收结果。

# 分步联调重新启动（2026-11-20）

当前实施计划见 [分步联调任务](tasks.md)，按 7 步执行；所有步骤均未验收。本次仅记录计划并对齐范围，未重新实施接口接入、未修改后端、未执行联调或部署。后续每步在本文件顶部新增实际命令、结果、证据、阻塞项及下一步入口。以下历史记录保留供追溯，不作为新一轮验收依据。

本次文档检查：在无网络、只读挂载 OpenSpec 的 Docker 容器中执行 `node /opt/openspec/bin/openspec.js validate integrate-assessment-review-backend --strict`，通过；`git diff --check` 通过，新增相对文档链接目标存在。纯文档修改，未运行代码测试或统计覆盖率。

# 当前状态：恢复 Mock 工作台

2026-11-20 按用户要求撤销当前结果评估服务端复核接入，恢复接入前源码快照中的 `AssessmentWorkspace` 页面、底部操作栏及历史导航；原 Mock 工作台和样式文件保留。移除 `LiveAssessmentWorkspace`、新历史复核视图、复核 API/类型及其缓存刷新引用。后端未提交改动全部撤销，PR 22 保留。本 change 未完成，不归档。以下为历史验证记录，不代表撤销后的版本验收结果。

本次回退验证：Docker 中 lint、类型检查通过；结果评估入口、原 Mock 工作台和任务事件 3 个测试文件共 81 项全部通过。完整 Compose 构建通过，独立完整栈及默认 API、worker、frontend 均健康。日志：`/tmp/rvport-mock-restore-check-retry.log`、`/tmp/rvport-mock-restore-compose-build.log`、`/tmp/rvport-mock-restore-isolated-up.log`、`/tmp/rvport-mock-restore-default-up.log`。未重跑完整前端单测；未修改后端源码，未提交代码。

# 本轮验证记录

## 已执行

- 前端 OpenSpec：在 `frontend` 执行 `openspec validate integrate-assessment-review-backend --strict`，通过。此 change 仅位于 `frontend/openspec/changes/`，后端 OpenSpec 未修改。
- 前端 Docker 类型检查：`pnpm typecheck`，通过。
- 前端 Docker lint：`pnpm lint`，通过。
- 前端 Docker 普通单测：`pnpm test` 首次完整运行共 1385 项，1384 通过、1 失败；唯一失败为知识库历史详情的旧文案断言。修正断言后定向运行 `pnpm test src/pages/project-detail/StageDrawer/components/FindingDetail/index.test.tsx`，2 项通过。完整测试日志：`/tmp/rvport-frontend-assessment-1120.log`。前端覆盖率按项目本轮约定暂不验收。
- 增补历史报告四类扫描来源、人工条目与无定位场景后，Docker 定向运行 `pnpm test src/pages/project-detail/StageDrawer/AssessmentReport/history.test.tsx`，7 项通过；随后重新执行 `pnpm lint` 通过。完整单测未在这两处仅测试与断言变更后再次全量执行，以上分别记录其验证范围。
- 2026-11-20 结果评估节点报错修复：readiness 缺少 `sources` 或 `aiBlockers` 时显示可重试提示并禁止生成；对候选、源码树和源码行也增加空值防护。Docker 定向运行 `LiveAssessmentWorkspace.test.tsx`，4 项通过；`pnpm typecheck` 与 `pnpm lint` 通过。本地 Vite 5173 已载入此源码修复；默认 8081 前端容器仍是旧镜像。
- 同日重新构建独立项目的 `frontend` 镜像并重建其服务，健康检查通过；镜像中的 `AssessmentReport` 资源包含新错误提示，结果评估深链接返回 HTTP 200。此项只验证资源交付和路由，未替代浏览器中的登录后交互验收。
- 后端 Docker 完整 Maven verify：1861 项，0 失败、6 跳过；JaCoCo 整体行 96.42%、分支 91.46%。受影响类均超过 90%，详见 `backend-handoff.md`。
- 根目录完整 Compose 构建：`DOCKER_DEFAULT_PLATFORM=linux/amd64 COMPOSE_PARALLEL_LIMIT=1 docker compose --env-file /tmp/rvport-assessment-1120.env build`，通过；包含当前前端生产构建和后端打包。首次未指定平台时 x64 Node 无法在 arm64 镜像运行；第二次改为 arm64 时，后端 `agent-cli` 的 x64 原生模块拒绝安装；最终按项目现有后端镜像的 amd64 架构构建成功。成功日志：`/tmp/rvport-compose-build-assessment-1120-amd64.log`。
- 独立 Compose 项目 `rvport-assessment-1120` 使用专用网络、五个新数据卷和独立端口。`docker compose --env-file /tmp/rvport-assessment-1120.env up -d --wait` 通过；第一次启动继承全局 amd64 选项导致本机 Redis 镜像平台不匹配，去掉全局平台选项后重试成功。七个默认服务均运行；backend、frontend、postgres、rabbitmq、redis、minio 的健康检查均为 healthy，worker 已正常启动。启动日志：`/tmp/rvport-compose-up-assessment-1120-retry.log`。
- 在独立容器及新数据库中验证开发管理员登录、首次改密、项目列表与新建项目均返回 200；该项目没有源码时，报告 readiness 返回 `canGenerateStandard=false`、input-preview 返回 `total=0`、latest 返回空当前报告，均为 200。前端根路径、结果评估深链接和 `/api/auth/csrf` 代理均返回 200。
- 上游 `dev` 已包含 PR 22 合并提交 `fc125e1`；本地工作分支已于本轮从 `7bc8563` 快进到 `fc125e1`。同步前以 `stash@{0}`（`pre-pr22-preserve-20261120`）备份并恢复全部未提交修改；78 个未跟踪文件全部保留。7 个重叠文件自动合并，无未解决文本冲突。PR 22 未修改本轮结果评估接口及 `0133` 数据库迁移。
- 默认本地库从已保存在 `.migration-reports/assessment-review-20261120/default-postgres-before-backend-update.dump` 的备份恢复到独立 Compose 项目 `rvport-assessment-legacy-clone`；只在该副本删除 27 条 `MIGRATION_INPUT_REF` 旧报告输入后，`0133-report-review-agent-stage` 迁移成功，完整 `docker compose up -d --wait --no-build` 的七个服务健康。用户明确要求按新 PR 契约删除不兼容旧数据，因此未保留旧类型兼容代码。
- 默认本地库在备份后按类型精确删除同样的 27 条旧报告输入；旧报告记录及其制品记录未删除。清理前次失败迁移遗留的 Liquibase 锁后，以 `rvport-backend:assessment-1120` 重建默认 8080 API 和 worker，均健康。数据库确认 `0133` 已应用、旧类型输入数为 0、Liquibase 锁释放。Chrome 中打开 `127.0.0.1:5173` 的该项目结果评估节点，已显示生成入口、知识库扫描 22 项及浮点分析 3 项候选；没有执行生成操作。
- `git diff --check`：通过。

## 待执行

- 前后端真实接口联调尚未记录可复现的正常生成、零发现生成、失败保留、跨页复核、人工补充、空清单、冲突及历史只读全流程证据；本次 Compose smoke 仅覆盖无源码项目的读取路径。
- 未执行 Git 提交、推送或 OpenSpec 归档。

## PR 22 同步后的验证（2026-11-20）

- 同步后修正两处本地扫描配置测试夹具：语言改为数组，补齐默认 `sourceArch` 断言。
- 修正 PR 22 的 Surefire `argLine` 覆盖 JaCoCo 注入问题：使用 `@{argLine} -Xmx512m`；补充同任务失败部署重试测试及已成功记录分支。
- 完整 Compose 当前源码构建成功，日志 `/tmp/rvport-pr22-compose-build-final2.log`；独立项目完整启动健康，日志 `/tmp/rvport-pr22-compose-up.log`；健康接口 `UP`、结果评估深链接可访问。
- 扫描器当前源码完整 runner 成功，321 项回归通过，各专项覆盖率门禁通过，日志 `/tmp/rvport-pr22-scanner-tests.log`。
- 后端首次未启用 JaCoCo 时 1863 项、0 失败、6 跳过；该次不作为覆盖率证据。启用后发现 source.deploy 包分支 88%，补测试后最终完整 verify 通过：1864 项、0 失败、6 跳过，整体行 96.39%、分支 91.44%，source.deploy 包行 95.14%、分支 90%。期间发生资源压力退出 137，已保留失败日志；成功日志 `/tmp/rvport-pr22-backend-tests-serial.log`，最终覆盖率目录 `.migration-reports/pr22-sync-20261120/backend-jacoco-final`。
- 前端 lint、类型检查通过；完整单测 227 个文件、1391 项，1387 通过、4 失败（风险分析两个 30 秒超时、环境页一个 60 秒超时、报告导航一条调用次数断言）。完整日志 `/tmp/rvport-pr22-frontend-tests-retry.log`。导航文件单独复查 18 项全过，日志 `/tmp/rvport-pr22-navigation-recheck.log`；风险分析和环境文件复查 40 项、37 通过、3 超时，日志 `/tmp/rvport-pr22-frontend-recheck.log`。这两个文件未被 PR 22 或本轮修改；前端普通单测验收仍未全通过，不将定向成功冒充全量成功。
- 未执行提交、推送或 OpenSpec 归档；同步前 stash 备份保留。

- 默认本地 API、worker 与前端均已更新为本次最终源码镜像，`docker compose up -d --wait --no-build --no-deps backend backend-worker frontend` 成功，日志 `/tmp/rvport-pr22-default-up.log`；默认网络健康接口 `UP`、原项目结果评估深链接可访问。
