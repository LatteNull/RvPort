# 本地验证与证据计划

本文件定义验收矩阵；本轮实际命令、退出码、covered/total、镜像/源码/CLI 身份、输入摘要及结果见 [实施与验收记录](acceptance-results.md)。不得复用上一轮单测或 828 项报告成功记录作为本轮证据。

## 矩阵

| 编号 | 层级与输入 | 必须断言 |
|---|---|---|
| V01 | 进程单测：短输出、双流交织、stdout 大量输出后 stderr 报错 | 小输出完整；分流限额和顺序；错误尾部仍可分类；无死锁 |
| V02 | 进程单测：Unicode 边界、无换行/单字节碎片、超长双流 | UTF-8 有效；head/tail 不重复；字节/片段/内存限制真实生效；截断/采集完成计数正确 |
| V03 | 进程及脚本单测：启动失败、stdin 失败、信号退出、清理不全 | 合成失败与真实退出分离；退出来源/耗时可核对；受管进程树回收，不影响其他任务 |
| V04 | 分类单测：固定错误事件和普通输出伪造相同标记 | 可信启动/认证/限流/服务/网络/沙箱正确分类；prompt/源码/工具回显不能伪造根因；未知保留 UNKNOWN |
| V05 | 脱敏单测与出口集成：秘密哨兵跨块、跨裁切、URL/头部/ANSI/源码 | 未脱敏内容不落盘、不写数据库、不广播、不出现在异常链；公共摘要限长且双语 |
| V06 | 报告单测：运行前、第一批、中间批失败及资源守护异常 | 真 task/attempt、可空字段、失败批次、已验证计数、Agent 版本来源；不从35%推断 |
| V07 | 报告/Worker 单测：主失败叠加结算/日志/清理异常 | 原故障保留，次要故障有界；取消/失去 attempt 不被误包装或晚写 |
| V08 | 报告/Worker 单测：暂时故障、永久故障、未知、耗尽 | 分类与实际调度决定一致；原错误码不丢失；不改变其他任务重试策略 |
| V09 | 检查点单测/事务验证：中间批失败、重投、配置/计划改变 | 仅保存验证成功批次；同身份复用、变更身份不混拼；原触发者/预算保留 |
| V10 | 兼容及权限：三个 Adapter、probe、测试比较、旧报告、甲乙账号 | 旧成功流程和个人配置隔离保持；无 diagnostics 可读；所有出口无越权 |
| V11 | 本地真实 DSH + 固定 AVX 同类输入 ≥800 项 | ≥25批，DSH 真正读取证据/源码并写结果，N个唯一有效结果，完整报告及正确草稿状态 |
| V12 | 同规模真实 DSH：中间批持续临时错误后解除 | 确保一次实际非零退出越过 CLI 内部重试；任务有失败诊断和自动恢复，已验证批次不重跑，全部结果最终发布 |
| V13 | 真实 DSH：认证失败、持续临时错误、取消 | 不可重试立即终结或有界耗尽/取消；无残缺报告、无后台进程泄漏，旧有效报告仍可读 |
| V14 | 真实进程长输出后失败及安全出口检查 | stderr 证据不被 stdout 挤掉；固定 DSH 能产生该模式则实际验证，否则明确由真实子进程夹具覆盖此边界，不能谎称 DSH复现 |
| V15 | 默认独立单测、额外数据库条件测试、Python 单测 | 默认 clean verify 独立通过；整体/受影响模块行/分支各≥90%，数据库测试不充当独立覆盖率补丁 |
| V16 | 覆盖率报告负例 | 缺失/空/旧 exec 或XML、源码不匹配、低行/分支覆盖率均被门禁拒绝，正式结果不被负例破坏 |
| V17 | 根目录完整 Compose build + 一次 up --wait | 所有默认服务当前源码构建，检查健康、日志、标准生成、DSH增强成功、失败详情/日志与恢复；前端仅现有代码构建，无修改 |

V11/V12 的本地模型接口应明确实现固定 DSH 所需工具调用协议；响应工具指令不能代替 DSH 执行真实文件读取、结果写入与后端校验。模型响应质量不是本轮本地协议验收的承诺。保留原示例、扩展源码和实际扫描输出的来源/许可/版本/摘要，不修改 `tools/`，不连接远程模型或真实 SSH 做故障注入。

## 命令基线

以下命令从仓库根运行，是 apply 阶段执行模板。使用新命名容器/专用报告目录，测试按模块依次运行，容器限制 6 GiB/2 CPU、Maven 1536 MiB；机器资源不足时调低并发，不能降低覆盖率门槛。

```powershell
docker build --target unit-test --build-arg 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' -t rvport-report-ai-diagnostics-unit:local -f backend/Dockerfile .
docker run --name rvport-report-ai-diagnostics-unit --memory=6g --cpus=2 -e 'MAVEN_OPTS=-Xmx1536m -XX:ActiveProcessorCount=2' rvport-report-ai-diagnostics-unit:local
docker cp rvport-report-ai-diagnostics-unit:/workspace/backend/target/surefire-reports .migration-reports/report-ai-diagnostics/surefire-reports
docker cp rvport-report-ai-diagnostics-unit:/workspace/backend/target/site/jacoco .migration-reports/report-ai-diagnostics/jacoco
```

`unit-test` 默认执行 `mvn -B clean verify`（带镜像缓存 settings/repository 参数）。覆盖率来源核验使用现有 `src/main/resources/analysis/coverage_gate.py start/verify`，须在本轮测试开始前建 receipt；需要常驻容器时显式执行与默认入口相同的 Maven 参数，不开启数据库测试环境变量。实际命令记录到验收结果。

自有 Python 全量运行现有 coverage/pytest 入口，新增本地模型/诊断夹具若不在现有 source 范围，显式加入统计和独立单测，不隐式排除。新增可执行验收辅助代码也要满足自有代码覆盖率规则。

独立 Compose 的 env/override 放在根目录忽略路径 `.migration-reports/report-ai-diagnostics/`，实施时创建专用项目、网络、卷、端口及假账号，不能复制真实部署凭据。下列文件须先创建，再执行：

```powershell
docker compose --parallel 1 --env-file .migration-reports/report-ai-diagnostics/compose.env -f docker-compose.yml -f .migration-reports/report-ai-diagnostics/compose.override.yml build
docker compose --env-file .migration-reports/report-ai-diagnostics/compose.env -f docker-compose.yml -f .migration-reports/report-ai-diagnostics/compose.override.yml up -d --wait --wait-timeout 180
```

CLI 锁、镜像和外部依赖缓存必须可追溯；外部下载失败与业务验收结果分别记录，不用旧业务镜像假装当前构建。原始诊断仅允许本地假凭据/合成数据，公开验收文档使用安全摘要，运行日志与状态留在忽略目录。

## 结束条件

所有矩阵完成且质量门槛通过，方可标记实施完成。外部原故障无法复现不等于验收失败，但必须有本地真实 DSH 成功、受控中途故障恢复和证据不足说明；真实 DSH 链路未跑通则相关任务保持未完成。用户需要后续提供的仅为脱敏任务/版本/模型/退出事实，不要求其发送密钥。
