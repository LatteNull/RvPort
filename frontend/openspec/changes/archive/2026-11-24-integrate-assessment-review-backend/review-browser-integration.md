# 第三步：问题列表与源码浏览联调

2026-11-23，完成任务 3.1/3.2。保持当前抽屉、全局列表、文件树、源码和依据面板的结构；成功报告接入真实读取组件，不将 Mock 列表或示例源码作为真实报告数据。

## 实现范围

后续“文件有 6 项却只显示一个标记”的修正见 [同文件全部问题定位](file-issue-markers.md)，新增独立文件查询、完整标记和同一行问题切换。

- 全局问题列表使用服务端分页、每页数量、排序、标题或路径搜索，以及复核状态、分析来源、条目来源、风险和问题类别过滤。切换过滤回到第一页；文件树不会限制全局问题列表。
- `draftSummary` 显示全报告统计，`filteredSummary` 显示当前过滤统计，不以当前页推断总数。分页与过滤携带已读取的 `draftVersion`；409 显示冲突并提供刷新，不静默接受混合版本。
- 明细保留四类分析来源、人工条目、无定位条目及多处定位；依据面板展示业务内容，完整原始依据默认折叠。尚未接入的包含、排除、批量复核、人工补充和确认操作不显示为可执行动作。
- 源码树支持原地展开/折叠、服务端路径搜索与逐目录分页，展示零发现文件。源码按报告固定 `sourceRevisionId`、`fileKey` 读取，每段最多 500 行，行号与问题定位使用绝对行号。原先进入目录/返回上级的列表交互已按用户反馈替换，见 [浏览排版调整](review-browser-layout.md)。
- 校验源码版本、文件标识与分段响应；二进制、不可读、空文件、加载失败分别反馈。不生成占位源码。抽屉关闭后不启动列表、明细、树或 context 查询。

当前搜索只承诺标题与路径。描述、修复原因和依据全文搜索仍按 [后端交接清单](backend-handoff.md) 记录，不在前端本地筛选冒充服务端全局搜索。

## 隔离数据与真实接口边界

复用独立项目 `rvport-assessment-step1-1120` 的 API、worker、数据库和对象存储，未连接默认部署数据库或真实 SSH。后端 Java 业务源码没有本轮修改；已有独立镜像仅用于当前 API 联调，不作为本轮完整后端构建或覆盖率证据。

在独立库创建两个新项目并上传源码压缩包。构建、知识库扫描前置状态为显式 SQL 夹具；普通及零发现报告由真实生成 API、队列和 worker 产出，生成阶段 13 个检查点通过。随后为普通报告补充读取验收夹具，共 56 个问题，覆盖四类来源、人工和无定位情况。此数据不能作为真实扫描或 AI 成功执行的证据。人工夹具最初遗漏 endLine 导致读取失败，已修正夹具范围后复验，没有增加旧数据兼容逻辑或修改后端。

真实 HTTP 复验 14 个检查点通过：两页各 10 条且无交集、版本携带、关键词匹配 5 项、四类来源过滤、人工来源过滤、无定位项、501–1000 及 1001–1201 行 context、二进制不可读及空文件。全局为 56 项、待复核 55 项；搜索后 5 项与全局待复核数保持区分。

独立 Docker Chromium 通过真实登录和 HTTP 读取检查分页、搜索、源码定位至第 1100 行、不可读/零发现/空文件、人工/无定位项和目录导航。1280、1440、1920 三档宽度的源码区域无横向溢出，未捕获页面运行异常或报告写请求。已人工查看 1440 截图。临时浏览器不连接用户本机 Vite 或默认 API。

## 验证与可复用命令

从仓库根目录执行。检查镜像提供依赖与未修改的根配置，当前 `frontend/src` 通过挂载读取；没有使用镜像内旧源码代替本轮源码。

```sh
docker run --rm --cpus=2 --memory=3g --network none \
  -v "$PWD/frontend/src:/app/src:ro" -w /app \
  rvport-frontend-check:scan-draft-fix sh -c '
    pnpm test src/pages/project-detail/StageDrawer/AssessmentReport/reviewPresentation.test.ts src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentReviewBrowser.test.tsx src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentReviewBrowser.test.tsx src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentSourceEditor.test.ts src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentGenerationPanel.test.tsx &&
    pnpm typecheck && pnpm lint && pnpm build'

docker run --rm --cpus=2 --memory=3g --network none \
  -v "$PWD/frontend/src:/app/src:ro" -w /app \
  rvport-frontend-check:scan-draft-fix pnpm test
```

定向 5 个文件、33 项通过；类型检查、lint、生产构建通过。完整普通单测结果见 [验证记录](validation.md)，不以定向通过替代整仓通过；前端覆盖率按当前约定暂不验收。

私有证据位于仓库根 `.migration-reports/assessment-step3-20261123/`，包含探测脚本、SQL 夹具、原始响应、日志、results.json 和 workbench-1280/1440/1920.png。含测试账号与运行数据，不进入公开源码。浏览器依赖安装和执行均在临时 Docker 容器完成，未给工程新增浏览器依赖或永久 E2E 设施。

## 交接

下一步执行第四步：单条/跨页批量 INCLUDE、EXCLUDE、RESTORE、排除原因、审计及版本冲突写入。第五步再接人工补充，注意分段源码的选区必须转换为绝对行号。第六步处理确认和历史，第七步清理遗留 Mock 并执行完整 Compose 构建及独立全服务启动验收。

本轮未修改后端、默认 Docker 部署或提交代码；工作区已有后端、Docker、模型配置及事件连接的并行修改保留。未进行完整 Compose 构建与全部服务启动验收，不提前归档。
