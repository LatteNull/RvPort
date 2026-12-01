# 源码基线相关包的独立单测覆盖率补验

验证日期：2026-12-01。分支：`dev`。

## 问题与修正

默认单测入口没有开启数据库条件测试。修正前，`clean verify` 的测试本身没有失败，但 JaCoCo 拒绝了三个包的分支覆盖率：`ai.migration` 为 885/985，`source.baseline` 为 1281/1442，`report.review` 为 1582/1759。此前启用数据库条件测试的验收结果不能代替默认独立单测入口的达标结果。

本次只补充后端测试，不修改业务实现、`pom.xml`、覆盖率门槛或统计排除项。新增 15 项测试，维护的四个测试类合计 17 项定向测试全部通过：

- `SourceAiResultRepositoryTests`：报告身份缺失、类型错误、复核版本或迁移投影版本变化；回滚期间禁止发布；结果登记、重绑和完成时的并发保护；按项目读取固定结果及发布回执。
- `SourceAnalysisChainRepositoryTests`：任务链和报告的项目隔离、恢复输入保留；KB/报告步骤入队、已有任务归属冲突、过期版本；步骤状态更新；损坏 JSON 和不可序列化 guard 不推进任务链。
- `MigrationRollbackRepositoryTests`：回滚回执读取、按操作者限制幂等查询；运行和任务同时终结的前置条件；回滚各阶段的条件更新，竞争失败后不得回写运行摘要。
- `ReportAiWorkspaceTests`：不可用源码仍保留导航和缺失原因；越界路径、重复路径、源码摘要变化；行号与内容摘要决定可引用的源码证据；重复分析身份；索引分页、Unicode 摘要、完整证据保留以及输入被删除的检测。

仓储测试使用 `JooqMockDatabase` 的 JDBC 响应队列，执行真实仓储方法并断言 SQL 约束、参数、映射结果、错误码和禁止的后续写入，不依赖运行中的 PostgreSQL。数据库集成测试仍作为额外验证保留。

## 实际结果

当前源码重新构建的单测镜像为 `rvport-baseline-coverage:1201-final`，镜像 SHA-256 为 `512af692843bc8cfd2c223336278207ca8c581faf5cc5017165e9e15a87ab0ba`。未设置任何数据库测试开关，也未连接 Compose 网络或数据库。容器限制为 6 GiB、2 CPU，Maven 堆上限 1536 MiB。

默认 Maven 参数执行 `clean verify` 成功：共发现 2608 项，实际通过 2595 项，失败和错误均为 0，13 项数据库条件测试按默认配置跳过。所有包的 JaCoCo 行和分支门禁均通过。

| 范围 | 行覆盖率 | 分支覆盖率 |
|---|---:|---:|
| Java 整体 | 28668/29711，96.49% | 13743/15017，91.52% |
| `cn.rvport.backend.ai.migration` | 1771/1846，95.94% | 893/985，90.66% |
| `cn.rvport.backend.source.baseline` | 1645/1674，98.27% | 1309/1442，90.78% |
| `cn.rvport.backend.report.review` | 1779/1887，94.28% | 1603/1759，91.13% |
| 后端自有 Python | 1515/1544，98.12% | 637/663，96.08% |

Python 全量 219 项通过。Java 报告包含当前编译输出的 1032 个类，统计包含未加载的自有源码，仅排除 jOOQ 自动生成代码。Python 统计范围是 `src/main/resources/analysis`、`bitcode`、`agentruntime` 及 `agent-cli` 的全部自有 Python，排除第三方 `node_modules`。`coverage_gate.py` 校验源码/测试指纹、采集会话、报告时间、非空 exec/XML、当前编译类与源码统计完整性，检查通过。

## 实际执行命令

以下 PowerShell 命令均从仓库根执行。为保留报告并继续运行 Python 和完整性校验，使用常驻测试容器；其中 Maven 命令与 `unit-test` 镜像的默认入口完全一致，没有添加数据库测试开关。

```powershell
docker build --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-baseline-coverage:1201-final -f backend/Dockerfile .
docker run -d --name rvport-baseline-coverage-final-1201 --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' --entrypoint sleep rvport-baseline-coverage:1201-final infinity
docker exec rvport-baseline-coverage-final-1201 python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/coverage-start.json
docker exec rvport-baseline-coverage-final-1201 mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-baseline-coverage-final-1201 python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-baseline-coverage-final-1201 python3 -m coverage json -o /tmp/coverage-python.json
docker exec rvport-baseline-coverage-final-1201 python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/coverage-start.json --python-json /tmp/coverage-python.json
```

报告保留在根目录忽略路径 `.migration-reports/baseline-unit-coverage-1201/`：`standalone-verify.log` 和 `before/` 是修正前失败证据；`targeted.log` 是定向测试；`final-build.log`、`final-verify.log`、`surefire-reports/`、`final-jacoco/`、`jacoco.exec`、`python-verify.log`、`python-coverage.json` 和 `coverage-verification.json` 是本次最终结果。第一次禁网尝试因 Maven clean 插件未缓存而失败，未产生测试结果；之后允许 Maven 下载依赖，仍不连接任何业务数据库。

## 独立 Compose 补验

复用本 change 专用的 `rvport-source-baseline-acceptance` 验收资源，与实际开发/测试部署的网络、卷、端口和账号隔离。当前源码完整构建后，一次启动全部默认服务并等待就绪：

```powershell
docker --context default compose --parallel 1 --env-file .migration-reports/source-baseline/compose.env -f docker-compose.yml -f .migration-reports/source-baseline/compose.override.yml build --builder default
docker --context default compose --env-file .migration-reports/source-baseline/compose.env -f docker-compose.yml -f .migration-reports/source-baseline/compose.override.yml up -d --wait --wait-timeout 180
docker exec -e RVPORT_ACCEPTANCE_PROJECT=rvport-source-baseline-acceptance rvport-source-baseline-http python3 /tmp/post-up-check.py
```

构建、启动和业务检查全部退出 0。六个提供 healthcheck 的服务均为 healthy；Worker 为 running，未把它描述为具有独立健康检查。API/Worker 本轮启动日志未发现 ERROR 或异常堆栈。固定的 828 项 AI 报告、源码工作区 READY、报告 readiness 和迁移 readiness 均读取成功。两类 readiness 各执行 21 次，热请求 p95 分别约 1051 ms 和 536 ms。

本地构建继续使用既有验收 Dockerfile 中经过固定哈希校验的缓存 LLVM 等第三方依赖，重新构建当前业务源码。后端运行镜像 SHA-256 为 `02f8174d23d3701d04fa51345cecd41005718e41dc9f18356756be32b89576ea`；这不是从零下载外部依赖的网络验收。未修改产品 Dockerfile、前端、工具源码或远程环境。

对应证据位于本次报告目录的 `compose-build.log`、`compose-up.log`、`compose-ps.json`、`compose-runtime.log` 和 `compose-business.log`。独立单测覆盖率来自前述无数据库的测试容器，不混入 Compose 运行覆盖率。
