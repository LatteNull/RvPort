# 源码基线与大报告联调夹具

适用 change：`add-source-git-baseline-management`。仅用于独立本地 Docker 资源，不能连接已有部署、真实 SSH 或生产模型。

`requests.json` 提供可复用请求模板与状态断言；`${...}` 必须替换为本次接口返回值，不能作为字面量提交。文件不是自动执行脚本。每次写请求使用新的 `Idempotency-Key`，重放场景保留原键和原体；使用正常登录会话及 CSRF。所有路径相对当前 API 根，响应按平台统一包装解包。初始化示例源码为：

```c
#include <immintrin.h>
__m256 add(__m256 a, __m256 b) { return _mm256_add_ps(a, b); }
```

在测试容器将源码打包上传，或在容器创建 Git 仓库并通过专用网络中的 HTTP Git 服务导入。首次实际提交记为 A；运行 AI 迁移后发布的项目提交记为 B；人工保存后记为 C。运行仓库 SHA 与项目 SHA 不是同一标识，回滚使用运行 history 返回值，源码管理和确认使用工作区摘要返回值。

## 本地模型与真实执行器

相邻 `../source_baseline_model.py` 是确定性本地模型协议夹具。环境必须设置 `RVPORT_ACCEPTANCE_PROJECT=rvport-source-baseline-acceptance`，通过容器内 Python 启动，服务监听 8000。普通 OpenAI 兼容 profile 使用 `http://fixture-model:8000/v1`、CHAT；绑定测试用户自己的 AI_MIGRATION 与 REPORT_AI_REVIEW，密钥只用本地假值。模型返回工具调用，真正执行命令的是当前构建的 Agent CLI / 动态执行器，不以内部 Java 适配器冒充实际链路。

迁移夹具追加注释并输出逐项结果，在执行器内验证 input/baseline 只读、项目 Git 和 Docker socket 不可见、后端密钥未下发。报告夹具通过当前 `reader.jar` 逐页读取完整证据，核对每页上限、最终 SHA-256、输入 ID 和结果覆盖率，输出 `output/read-proof.json`。这些判断只验证协议，不代表真实 AI 的迁移效果。

## 执行顺序与预期

1. 导入 A → KB → 普通报告；无需 x86 构建。首次导入不自动扫描。
2. 用迁移 API 执行 B，检查 initial/base=A、head=B、BASELINE_PENDING；再人工新增 C，pending=2。六类分析/报告创建均不得绕过门禁。依赖分析可能优先返回缺少有效 x86 构建的错误，不能据此认为已经可运行。
3. 用明确 A/C 请求 diff。源码管理摘要不含 diff；确认 C 后同一提交对仍可读取。
4. 分别在三个候选提交上执行 NONE、KB_STANDARD、KB_AI_ENHANCED；后两者等待 chain=SUCCEEDED，检查操作者不变、本链 KB 被纳入。NONE 不产生链。
5. 订阅项目事件并断线重连，核对 `source.workspace.updated`、`source.commit.updated`、`source.baseline.updated` 的 source/version、双语说明以及可空 taskId。
6. 在新项目执行 AI B，soft 回滚仅改运行视图；hard 回滚产生项目 C/AI_REVERT，base仍为 A，旧 B 的运行源码可读。确认 C 后第五来源为 RESULT_PROVENANCE，不产生重复缺陷。
7. 甲拥有项目，乙逐一请求源码、历史、diff、会话、链、SSE 应拒绝；甲访问平台 admin API 应拒绝；管理员按现有项目权限访问，不能伪造原任务 actor。

## 大数据与故障夹具

`SourceBaselineLargeQueryTests` 在显式开启 `RVPORT_SOURCE_BASELINE_DB_TEST`、`RVPORT_SOURCE_BASELINE_LARGE_TEST` 的独立 PostgreSQL 上生成 828 项、至少 52.8 MB 的不重复正文，比较原 SQL 与轻量继承/迁移投影。数据库 URL 只通过验收环境变量注入。此测试记录 SQL/EXPLAIN，不代替 HTTP 和 Agent 验收。

HTTP 夹具须先通过真实导入和 KB 创建当前有效来源，再在专用库复制合成扫描证据；每条保留有效路径/源码/事实身份，至少一条超过 256 KiB，累计应复核证据超过 16 MiB。先生成普通报告，确认 READY 和完整 828 项，再测 API 冷启动首请求及 20 次热请求，随后生成 AI 报告。不能用压缩后磁盘大小替代逻辑字节数，也不能以门禁提前返回掩盖慢查询。

报告恢复：保存前几批检查点的 index/hash/创建时间、task actor/input 摘要和预算；强制停止本次 Worker 并重新启动，等待失联围栏及持久投递修复，核对同一 task 成功、retryCount 增加、旧批未重写、全量结果无漏项。超过次数上限应明确失败。

动态执行器恢复：在本地模型工具命令中先写入 source 部分文件并等待，通过精确容器 ID 和 `rvport.role=ai-executor` 归属标签注入中断；同任务新 attempt 必须保留部分文件且重新验证 input/baseline。取消场景调用任务取消 API，检查没有项目提交、会话释放、容器清理。任何故障注入仅命中本次测试任务，不做全局容器删除。

配额反例：仅对隔离 Worker 临时配置更小的 `rvport.report-ai-review.max-workspace-bytes`，保留合法配置约束，API 正常创建输入后由执行端实际计量拒绝；核对 typed error、实际/上限、retryCount=0、没有新完整报告，随后恢复配置。v1/v2 身份和错误边界由 `ReportAiReviewRuntimeTests`、`ReportAiCheckpointRepositoryTests`、预算/读取器单元测试共同覆盖。

完整断言矩阵与最终执行证据见后端 change 的 `verification-plan.md`、`acceptance-results.md`。`implementation-notes.md` 保留历史过程。敏感会话、原始 SQL 数据、完整日志和实际运行 SHA 均保存在本次忽略的验收目录，不能提交到公共源码。
