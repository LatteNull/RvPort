# 验收计划

本文规定验收标准；实际执行结果见 [acceptance-results.md](acceptance-results.md)。此前31秒数字是explore阶段同类本地基线，不是本change完成证据；本轮使用相同独立资源重新采集旧实现和优化后的完整HTTP样本。

## 数据与资源

- 专用Compose项目、网络、数据卷、假账号及本地源码，不连接已有部署库或真实SSH，不调用远程模型。
- 基准数据至少800个唯一item、100个文件，包含不同路径、目录、重复主排序值、零发现/不可读文件、依赖与未定位项、人工项以及三种复核状态；AI正文可用标明来源的本地夹具，不以复制ID凑数。
- 两组manifest文本大小至少38,000,000 bytes及约53,000,000 bytes；同时记录pg_column_size、文本bytes、条目正文与派生投影体积、SHA-256。两组均运行主接口、关键词、过滤/排序及深页用例。
- CPU/内存：API 2CPU/2GiB（JVM1GiB）、PostgreSQL 1CPU/1GiB；Worker 2CPU/4GiB并发1，其余256–512MiB；单元测试6GiB/2CPU、Maven1536MiB。性能测量不与构建/其他测试并行，不通过增资源取得对照收益。

## 验收矩阵

| 编号 | 验证 | 必须断言 |
|---|---|---|
| Q01 | 旧算法语义基线和新查询对照 | 所有过滤/排序组合、null、未知风险、createdAt、UUID平局、中文/补充字符/字段边界一致 |
| Q02 | 搜索白名单 | 原始/AI/人工/展示证据/排除说明仅正文命中；大小写、空白、特殊字面字符、深度/异常结构；隐藏字段不命中 |
| Q03 | 文件树 | 固定文件全集、根/子目录/关键词、非法parentKey、零发现/不可读、未知路径、目录祖先计数；不读正文 |
| Q04 | 分页和统计 | 默认/最大页/深页/空页、全局和过滤计数、无重复漏项、hasMore；无效参数保留错误 |
| Q05 | 投影写入与故障 | 新报告发布、人工新增/处置/批量、幂等、回滚、版本冲突、投影缺失、AI迁移应用/回滚/恢复的相关字段 |
| Q06 | 历史补齐和重启 | 空库初始化、既有大报告升级、缺索引与版本过期、多进程启动、失败重试、旧应用写入后再升级；不改事实/审计/确认 |
| Q07 | 一致读取快照 | 并发人工修改期间页/计数/版本不混合，携带旧版本409，未加长时间排他读取锁 |
| Q08 | 权限和共享调用 | 两用户/两项目/两报告，详情及源码定位无越权；历史固定源码、确认/下载字段完整，继承/迁移轻量链路不退化 |
| Q09 | 默认独立单测 | Java及自有脚本正常/边界/异常，未开启条件DB测试仍通过；全部包/文件完整统计 |
| Q10 | 覆盖率和来源门禁 | 整体及受影响完整模块行/分支各≥90%，当前源码/exec/XML/session/编译类，缺失/空/旧报告及低覆盖率拒绝 |
| Q11 | 数据库性能 | 同数据旧/新SQL EXPLAIN ANALYZE/BUFFERS，页和投影读取量/查询次数；无逐item的大manifest提取或全正文内存分页 |
| Q12 | HTTP性能 | 主接口各预热1次测10次p95≤2秒，中位数改善≥90%；应用冷启动首次≤5秒；关键词/过滤/深页p95≤3秒；同时读取5轮各≤5秒 |
| Q13 | 完整Compose | 根目录完整build，单次up -d --wait，默认服务健康/Worker注册/日志，普通报告生成→树/列表→人工增改→确认→历史及下载 |

旧实现的中位数对照每组至少保留3个有效预热后样本；已采集的更多样本全部保留。最终优化版本严格按各主请求预热1次后10次采样，不减少验收样本。

Q01/Q02使用现有算法作为测试参照，不在生产保留慢路径备用。Q05/Q06涉及数据库事务另补真实独立数据库验证，但不能替代Q09独立单元测试。Q11需要结构断言，不仅依赖容易抖动的耗时。Q12使用完整HTTP读取时间，分别记录响应大小、total/items/摘要、全部原始样本、nearest-rank p95；冷启动不清全机缓存或影响其他容器。性能负例应让旧查询在同数据上暴露缺陷，不能造空证据或降低输出要求。

## 实际执行命令模板

以下从仓库根执行。使用本change独立资源名称，配置/日志位于 `.migration-reports/report-workspace-query-performance/`；不要提交凭据或运行数据。启动前由实施创建受限资源override及专用env。

```powershell
docker build --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-report-query-unit:local -f backend/Dockerfile .
docker run -d --name rvport-report-query-unit --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' --entrypoint sleep rvport-report-query-unit:local infinity
docker exec rvport-report-query-unit python3 src/main/resources/analysis/coverage_gate.py start --receipt /tmp/report-query-start.json
docker exec rvport-report-query-unit mvn -B -s /opt/maven-cache/settings.xml '-Dmaven.repo.local=/opt/maven-cache/repository' clean verify
docker exec -e PYTHONPATH=/workspace/tools/memory-order-analyzer/python rvport-report-query-unit python3 -m coverage run --branch --source=src/main/resources/analysis,src/main/resources/bitcode,src/main/resources/agentruntime,agent-cli -m pytest -q src/test/python
docker exec rvport-report-query-unit python3 -m coverage json -o /tmp/report-query-python.json
docker exec rvport-report-query-unit python3 src/main/resources/analysis/coverage_gate.py verify --receipt /tmp/report-query-start.json --python-json /tmp/report-query-python.json
docker compose --parallel 1 --env-file .migration-reports/report-workspace-query-performance/compose.env -f docker-compose.yml -f .migration-reports/report-workspace-query-performance/compose.override.yml -p rvport-report-query build
docker compose --env-file .migration-reports/report-workspace-query-performance/compose.env -f docker-compose.yml -f .migration-reports/report-workspace-query-performance/compose.override.yml -p rvport-report-query up -d --wait
```

新可执行夹具若位于当前Python source范围外，另执行完整模块单测和行/分支统计，纳入最终统计说明。Java排除仅允许已有jOOQ生成代码等明确非自有逻辑；第三方排除有依据，不缩小业务包分母。SQL迁移与补齐代码需独立单测及实际数据库验证；脚本运行在Docker，不在宿主安装依赖。

导出 Surefire、JaCoCo HTML/XML/exec、Python覆盖率、投影/迁移验证、SQL计划、HTTP样本及Compose日志。任何必需项失败保留未完成状态，先定位差异；本地证据不能冒充外部环境实测，不自动sync/archive/commit/push。
