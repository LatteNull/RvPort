# 第七步：清理与整体验收

2026-11-23。仅清理前端报告联调范围；不提交、不推送、不更新默认部署，后端既有并行修改保持原样。

## 清理范围

- `AssessmentWorkspace` 只组合真实生成面板，不再根据 `live` 是否传入切到 Mock。
- 人工修复入口只读取当前有效的非空确认清单；删除模拟补丁、模拟执行、localStorage 草稿和模拟活动流。
- 删除旧报告组织视图、旧生成 Hook、migration-input API、旧输入及源码组织类型和查询键。原来只覆盖已删除演示实现的测试同步删除；真实生成、复核、人工补充、确认和历史测试保留。
- 知识库、依赖、浮点和内存序分析继续展示来源详情，现有链接指向 `/projects/{projectId}/steps/report`。来源旧状态仅作历史事实，不能用来推断当前草稿状态；不再存在旧 migration-input HTTP 请求实现。
- 迁移修复模型的独立预览仍属其他功能范围；报告生成不读取该 localStorage，个人 `REPORT_AI_REVIEW` 使用真实绑定。

## 独立环境

- Compose 项目：`rvport-assessment-step7-1123`。
- 专用镜像标签：`rvport-{frontend,backend,minio}:assessment-step7-1123`。
- 网络：`rvport-assessment-step7-1123-infra`；五个卷均由本项目名派生，不复用默认部署。
- 配置与运行证据：根目录 `.migration-reports/assessment-step7-20261123/`，不属于公开源码。
- API/worker 各限制 2 CPU、2 GiB，JVM 最大堆 1 GiB；数据库、消息队列、Redis、MinIO 和前端分别设置资源上限。Compose 构建顺序执行；后端 C++ 工具并发沿用 Dockerfile 的 2。

## 实际验证

2026-11-23 完成当前源码验收，2026-11-24 中断恢复后核对私有证据及服务健康。以下结果来自第七步重新执行，不以第一至六步的旧记录代替。

| 检查                                        | 实际结果                                                                                                                         | 私有证据                                                                                                      |
| ------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| 前端 lint、类型检查、完整普通单测、生产构建 | 通过；223 个文件、1459 项单测全部通过                                                                                            | `rvport-step7-frontend.log`                                                                                   |
| 最后删除未使用类型及旧 Footer 后的静态复查  | 类型检查、lint 通过                                                                                                              | `rvport-step7-final-static.log`                                                                               |
| 当前源码根 Compose 完整顺序构建             | backend、frontend、minio 全部成功                                                                                                | `rvport-step7-compose-build.log`                                                                              |
| 全部默认服务一次 `up -d --wait`             | 七个默认服务运行，六个有健康检查的服务 healthy；worker 通过真实任务处理验证                                                      | `rvport-step7-compose-up.log`、`services.json`                                                                |
| 正常及零发现报告生成                        | 真实 API 与 worker 成功、原键幂等、全局分页与四类过滤、分段与不可读源码通过                                                      | `probe.py`、`verify-results.json`、生成响应                                                                   |
| 单条及跨页批量复核                          | 六组浏览器流程通过，另有六次 HTTP 断言通过；页面异常为空                                                                         | `step4-results.json`、`step4-http-results.json`                                                               |
| 人工补充                                    | 八组真实生产 Monaco 键盘选区流程、11 次 HTTP 边界检查通过；页面异常为空                                                          | `step5-results.json`、`step5-http-results.json`                                                               |
| 确认与历史                                  | 九组流程通过；四类来源、人工、无定位快照、HTML/JSON 摘要不变、确认后失效、两类空清单及修复入口门禁；页面异常为空                 | `step6-results.json`                                                                                          |
| 失败保留                                    | AI 任务超时并经服务端重试终止后，上一份成功报告仍为 currentReport；终态 `TASK_HANDLER_FAILED`，worker 原因为 `REPORT_AI_TIMEOUT` | `failure-results.json`、`failure-failed-task.json`、`failure-failure-retains.json`、`failure-worker-tail.log` |
| 三档桌面                                    | 1280、1440、1920 宽度截图已保留并检查代表性布局                                                                                  | `step4-*.png`、`manual-*.png`、`history-*.png`                                                                |

前端覆盖率按当前约定暂不验收。第七步未修改后端或工具源码，未重新宣称其单测或 90% 覆盖率达标；根 Compose 构建不能替代这些检查。前端构建仅有既有大 chunk 提示，测试环境有 jsdom 样式能力提示。

独立库的首次 schema 探测有 `databasechangeloglock` 尚不存在的日志，随后 Liquibase 初始化完成，服务健康且业务任务通过。AI 超时为故意配置不可达回环地址的失败验收，不代表真实模型成功路径通过。此前第二步真实 AI 成功证据仍单独归属第二步。

## 实际命令与重用

以下命令从仓库根目录执行。独立配置仅含本地验收凭据，保存在私有证据目录；禁止替换成默认 `.env` 或默认部署项目名。

```sh
cd /Users/dh/Desktop/ISCAS/RvPort

docker run --rm --cpus=2 --memory=3g --network none \
  -v /Users/dh/Desktop/ISCAS/RvPort/frontend/src:/app/src \
  -w /app rvport-frontend-check:scan-draft-fix \
  sh -c 'pnpm lint && pnpm typecheck && pnpm test && pnpm build'

COMPOSE_PARALLEL_LIMIT=1 docker compose \
  --env-file .migration-reports/assessment-step7-20261123/acceptance.env \
  -f docker-compose.yml \
  -f .migration-reports/assessment-step7-20261123/compose.override.yml build

# 首次使用已执行：docker network create rvport-assessment-step7-1123-infra
docker compose \
  --env-file .migration-reports/assessment-step7-20261123/acceptance.env \
  -f docker-compose.yml \
  -f .migration-reports/assessment-step7-20261123/compose.override.yml up -d --wait

docker compose \
  --env-file .migration-reports/assessment-step7-20261123/acceptance.env \
  -f docker-compose.yml \
  -f .migration-reports/assessment-step7-20261123/compose.override.yml ps
```

检查容器的 `package.json`、`pnpm-lock.yaml`、`vitest.config.ts` SHA-256 与宿主当前文件逐一一致，源码通过挂载读取。生产浏览器访问的是这次根 Compose 构建的 Nginx 前端，不是旧 Vite 产物。

私有目录保留 `probe.py`、`step4/5/6-browser.cjs`、HTTP 脚本和分析夹具 SQL。前置构建与分析运行使用明确标记的 SQL 夹具，环境为禁用的 `invalid.invalid` SSH，未执行真实 SSH；报告生成、复核、人工补充、确认与下载均走真实接口。四类来源、人工与无定位阅读条目含显式夹具，不冒充真实扫描器产物。脚本依赖特定验收数据状态，不能不清楚前置状态就重复注入同一 SQL。

浏览器在独立容器运行 Chromium 和 playwright-core。容器 HTTP 服务名以 Chromium 参数设为安全来源以模拟生产 HTTPS，仅影响验收浏览器。人工选区使用原生 EditContext 键盘操作，不修改 Monaco 模型伪造源码。

## 验收脚本调整与范围

- 新草稿版本为 1，旧脚本以版本 0 测 409 时实际正确返回 400；改用合法但不匹配的版本后，真实 409 通过。
- 容器服务名的 HTTP 安全上下文及 Monaco 新版 EditContext 定位器调整后，浏览器流程通过。
- 全局有多页待复核时，处理当前一页仍被正确阻断；后续显式处理剩余全局条目再确认。
- 零发现和全部继承排除的 AI 输入会跳过模型调用并成功生成；不能据此验证失败。最终使用仍需 AI 复核的真实输入等待同一任务完成重试，保留原报告验证通过。最初 90 秒观察超时不作为服务端失败；`failure-resume.py` 观察原任务终态，没有重复创建该任务。

## 保留的后端交接边界

- 搜索当前只支持标题、中英文标题和路径，界面准确写“搜索标题或路径”；依据全文搜索没有交付，仍保留在 [后端交接](backend-handoff.md)，不以当前页搜索替代服务端全文搜索。
- 非法旧生成字段的错误分类与通用 readiness 的旧命名保留原交接记录；实际工作台发送新契约并使用报告专用 readiness，不依赖旧名称。
- 本步不恢复真实修复执行、CI、公开 E2E 支持设施或旧数据兼容。
- 独立 Compose 服务及证据保留供复核；仅清理本步临时浏览器容器。不更新默认部署、不提交、不推送。

## 规范收尾

2026-11-24 严格验证后归档为 `2026-11-24-integrate-assessment-review-backend`，更新五项前端主规范。复查时同步移除主规范中过时的本地异步替身及 localStorage 恢复表述，明确服务端全报告范围的标题与路径搜索。未归档其他 change。

归档后 `openspec validate --all --strict`：33 项全部通过，0 失败；`git diff --check` 通过。11 月 24 日七服务健康复查见私有证据 `health-recheck-20261124.txt`。本步临时浏览器容器已删除，验收服务及数据卷保留。
