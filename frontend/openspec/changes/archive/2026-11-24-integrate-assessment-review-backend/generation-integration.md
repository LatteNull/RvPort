# 第二步：报告生成与恢复联调（2026-11-20）

## 当前结论

后续补充：已只读核实默认本地环境“测试项目 02”的 AI_ENHANCED 报告 03008502-a043-4795-8a6c-6afe3d7b6ded，任务成功，8/8 输入完成有效复核，详见 [最新验证记录](validation.md)。AI 成功路径证据现已补齐，任务 2.3 已完成。下文沙箱失败是此前独立测试栈的实际限制，不能扩展为当前默认环境不可用的结论。

标准生成、成功且零发现生成、排队任务读取恢复、重新生成基线、失败保留上一报告和源码 Context 变化已验证。个人 REPORT_AI_REVIEW 的资格判断及未配置/失效阻断已接入；当时 AI 成功执行受独立测试容器 Landlock 能力限制，未验收；现已由上方默认环境的实际成功记录补齐。

前端仍从原 `AssessmentWorkspace` 入口进入，复用其 `AssessmentWorkspace.module.scss`，未修改 SCSS。当前生产入口的生成部分读取后端；生成成功后呈现真实报告身份、草稿摘要和下载。问题目录、分页与复核操作按第三至六步继续接入，当前不把预览问题、预览源码或本地确认清单混入真实报告。原预览交互保留在原组件内供既有测试使用，不作为服务端失败的自动回退。

后续联调按用户截图反馈新增了入口独立 CSS Module，并调整来源、生成方式及操作区布局，详见 [最新验证记录](validation.md)。前文“未修改 SCSS”仅描述第二步初次接入时的快照。

## 前端实现

- `useAssessmentGeneration.ts` 负责报告专用 readiness、latest、候选预览、固定报告及任务详情；readiness 和 latest 独立加载。同一数据复用领域缓存键，不重复建立订阅。
- 提交采用 mode、selectionToken、sourceRevisionId、baseReportId、expectedDraftVersion 和独立 Idempotency-Key。网络失败重试同一请求沿用原键，成功后的新操作换键；409 刷新权威资格及基线，不静默重试。
- 任务状态以后端项目 SSE 为主：连接正常时不定时轮询任务或 latest，报告进度事件直接更新对应任务缓存，终态事件刷新最终任务和报告结果。连接未建立或断线时，进行中的任务与 latest 以 15 秒间隔兜底查询；连接建立、重连及页面恢复前台时补查当前项目的报告状态。连接状态按项目及认证会话隔离，沿用现有 SSE 连接。没有定时器推断成功，也不再从 localStorage 判断是否已生成。
- 重新打开时从 latestGeneration.taskId 恢复任务；成功结果来自 currentReport，再读取固定报告详情。失败的 latestGeneration 不覆盖成功 currentReport 的内容或状态。
- 来源变化、环境/构建/四类分析完成和报告终态会刷新结果评估缓存。异步提交作用域含项目、源码、选择令牌及登录代次，关闭、切换项目或登录状态变化后不应用旧请求的 UI 更新。
- AI 资格依赖服务端 canGenerateAi/aiBlockers，其配置入口指向个人 `REPORT_AI_REVIEW`；不依据项目或个人预览 localStorage 放行。
- 原 Mock 的确认回调和底栏不参与真实生成区；当前尚未接入确认的阶段不能进入迁移修复。

## 真实联调环境与数据范围

继续使用第一步创建的独立 Compose 项目 `rvport-assessment-step1-1120`、API 38080、专用网络及五个新卷；默认 8080 和默认服务未更新。

本步后端源码未变化，使用第一步从当前源码重新编译的 `rvport-assessment-step1-backend:local`，没有以历史源码镜像替代变更验证。两个专用项目的源码 ZIP 通过真实上传 API 导入。成功构建、成功知识库扫描及一项/零项发现以隔离库夹具准备，禁用的 SSH 环境只作关联记录（host 为 invalid.invalid），没有连接真实 SSH 或声称执行过真实扫描。报告本身由真实生成 API、RabbitMQ 和 worker 创建，不再使用第一步的人工报告夹具。

证据目录为根 `.migration-reports/assessment-step2-20261120/`，包含探测脚本副本、前置 SQL、响应、事件、日志及任务/报告引用，不进入公开源码。

| 场景                | 实际结果与证据                                                                                                                                                                                                                                             |
| ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 资格和候选          | 一项发现项目 canGenerateStandard=true、预览 total=1；零发现项目预览 total=0 但仍可标准生成                                                                                                                                                                 |
| 普通生成与幂等      | POST 入队并返回 taskId/reportId；同键同请求返回同一任务；真实 worker 最终生成 SUCCEEDED 报告                                                                                                                                                               |
| API 重启恢复        | 独立 worker 暂停时入队，重启独立 API 后 latest 与任务详情仍指向同一 QUEUED 任务，未重复生成                                                                                                                                                                |
| worker 恢复边界     | 本次重启遇到领取/注册竞态，原消息进 DLQ，任务仍 QUEUED；保存证据后仅重投已核对的独立任务，才完成执行。自动恢复存在后端问题，不能宣称这一边界无人工干预通过                                                                                                 |
| 零发现              | 真实 worker 成功生成，固定报告 draftSummary.total=0                                                                                                                                                                                                        |
| 重新生成            | 复制服务端重新生成基线后成功生成新报告；上一报告 writable=false                                                                                                                                                                                            |
| AI 未配置           | 合法 AI 请求返回 409 REPORT_AI_MODEL_NOT_CONFIGURED，不要求普通报告配置模型                                                                                                                                                                                |
| AI 绑定             | 在独立库测试用户保存个人 Profile + CODEX Runtime，readiness.canGenerateAi=true、aiBlockers=[]；未使用真实凭据或外部模型                                                                                                                                    |
| AI 执行阻断         | 真实 AI 任务返回 FAILED、REPORT_AI_SANDBOX_UNAVAILABLE；只读查询 Landlock ABI 返回 -1、errno=38（ENOSYS）。没有关闭、替换或放宽沙箱；未验证模型输出成功路径                                                                                                |
| 失败保留            | 上述真实失败后 currentReport 仍为前一成功普通报告，latestGeneration 指向失败报告                                                                                                                                                                           |
| 绑定失效            | 禁用该独立 Profile 后 canGenerateAi=false、aiBlockers 非空，canGenerateStandard 仍为 true                                                                                                                                                                  |
| Context 变化        | 上传新源码后 currentReport=null、标准生成不可用，旧 Context 请求 409 REPORT_CONTEXT_CHANGED；旧报告仍可读且 readOnlyReason=REPORT_CONTEXT_CHANGED                                                                                                          |
| SSE                 | 实际重放正常生成任务的 task.started、进度和 task.succeeded，任务与报告引用正确                                                                                                                                                                             |
| 前端组件与真实 HTTP | 在 Docker 的 jsdom 渲染环境挂载当前工作台，使用 request 拦截器和真实 HTTP 传输登录独立后端，恢复零发现报告、点击重新生成，真实 worker 完成后页面下载引用由旧报告变为新报告；API 响应未模拟。证据 frontend-http-result.json。此项不是 Chrome 浏览器布局验收 |

## 命令与结果

命令均从仓库根调用 Docker；实际环境文件位于 `/tmp/rvport-assessment-step1.env`，独立凭据不写入本文。

```sh
# 准备第二步专用项目及分析夹具（prepare 先生成 SQL，然后导入）
docker run --rm --platform linux/amd64 --cpus=1 --memory=512m \
  --network rvport-assessment-step1-1120-infra \
  -e COMPOSE_PROJECT_NAME=rvport-assessment-step1-1120 \
  -v /tmp/rvport-assessment-step2-probe.py:/probe.py:ro \
  -v "$PWD/.migration-reports/assessment-step2-20261120:/evidence" \
  --entrypoint python3 rvport-assessment-step1-backend:local /probe.py prepare
docker exec -i rvport-assessment-step1-1120-postgres-1 \
  psql -U rvport -d rvport -v ON_ERROR_STOP=1 \
  < .migration-reports/assessment-step2-20261120/analysis-fixture.sql
```

同一探测命令的其余阶段为 enqueue、recover、finish、ai、ai-blocked、context-change、events。enqueue 前仅停止独立 worker；recover 前重启独立 API，验证后恢复 worker。`ai` 通过仓库既有回环模型夹具准备绑定，但在沙箱处失败，因此没有对应成功结论。成功记录阶段共 41 个 HTTP 检查点，不将 ai 的失败执行计入成功验收。探测重复轮询次数以各阶段 results.json 为准。

```sh
docker compose --env-file /tmp/rvport-assessment-step1.env \
  -f docker-compose.yml -f /tmp/rvport-assessment-step1.override.yml stop backend-worker
docker compose --env-file /tmp/rvport-assessment-step1.env \
  -f docker-compose.yml -f /tmp/rvport-assessment-step1.override.yml restart backend
docker compose --env-file /tmp/rvport-assessment-step1.env \
  -f docker-compose.yml -f /tmp/rvport-assessment-step1.override.yml up -d --wait backend backend-worker
```

前端以 `rvport-frontend-check:scan-draft-fix` 为依赖及构建环境，挂载当前 frontend/src，配置 `--cpus=2 --memory=3g`，普通单测与检查使用 `--network none`。本步依赖和构建配置未修改。

- 定向普通单测覆盖新 Hook、生成区、SSE、原工作台和入口，首次修正异步缓存断言和新增失效范围后 98 项通过；最终补充事件回归和沙箱错误提示测试后 100 项通过，详见 validation.md。
- typecheck、lint、生产构建通过。首次 lint 失败为测试导入排序，Docker 内修正后复验通过。
- 全量普通单测：229 个文件、1429 项，1424 通过、5 失败，仍为第一步已在回退点复现的 history.test.tsx。后续新增报告事件回归、沙箱错误中文提示及其测试，并清理一处 Context 事件判断，执行受影响定向测试；不将其宣称为全量重新通过。
- 渲染层与真实 HTTP 单项联调通过。首次断言误把 Ant Design 关闭后保留的隐藏弹窗当作未关闭，改为检查不可见后通过；未为此改动业务实现。
- 前端覆盖率暂不验收；后端未改源码，未执行新的后端单测或覆盖率。

日志均以 `/tmp/rvport-assessment-step2-` 为前缀，关键记录包括 frontend-check.log、build-check.log、final-check.log、full-tests.log、live-http-ui.log、finish-retry.log、ai.log、ai-blocked.log、context-change.log、events.log；副本放在上述证据目录。未执行完整 Compose 构建和全部七服务验收，留到第七步；未更新默认 Docker 前端，未提交或推送。

## 交接

第二步标准链路可供继续接入问题区。任务 2.3 的 AI 成功路径已由后续实际成功记录补齐；此前独立环境限制继续保留，后端还应明确区分模型配置可用与实际执行环境可用。worker 领取/注册竞态另见 [后端交接清单](backend-handoff.md)。未获用户后续指示前保持后端源码不变。
