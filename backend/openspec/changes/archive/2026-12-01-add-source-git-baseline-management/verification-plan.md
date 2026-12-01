# 独立本地验证计划

状态：实施验收中；逐轮实际结果见 [实施验证记录](implementation-notes.md)，任务勾选见 [任务清单](tasks.md)。下列矩阵定义验收要求，不代表各项已经完成。单元测试不能由 Compose 回归替代。所有依赖安装、Git 夹具生成、编译、测试、覆盖率和代码生成在 Docker 内进行；宿主机只编辑、调用 Docker、读取导出报告。

## 1. 夹具与验收矩阵

在 backend 测试目录维护可复用的本地夹具与响应断言；不依赖真实远程 Git、SSH、生产模型密钥或已有数据库。实际提交 SHA 在容器生成；A/B/C 为别名，不是可提交的 API 字面量。使用普通用户甲、乙和管理员验证项目隔离、个人模型作用域与审计。

| 编号 | 场景 | 关键断言 |
|---|---|---|
| F01 | Git 首次导入 A | 实际 checkout SHA 等于 initial/baseline/head；不自动分析；凭据不回传 |
| F02 | 压缩包首次导入 A | 容器内 git init+commit；准确文件字节/hash、模式和路径；来源仍 ARCHIVE |
| F03 | AI B、人工 C 连续发布 | initial/base=A、head=C、pending=2；版本身份不同；未移动 active |
| F04 | 同内容保存/导入 | NO_CHANGES，无空提交/新 revision/提交 SSE；会话结束 |
| F05 | 后续导入及分叉 | archive 删除被记录；Git 快进保留修复；非快进明确拒绝、不覆盖本地 |
| F06 | 旧 activate 和 activate=true | 拒绝绕过，任务/导入/事件/active 均不新增副作用 |
| F07 | 仅确认 C | baseline=C，generation 增加，head不变；无分析链；历史 A/B 可读 |
| F08 | 四类扫描及两种报告门禁 | READY/EDITING/PENDING/RECOVERY/UNINITIALIZED 表驱动验证；创建不漏、无副作用 |
| F09 | 可选 x86 回归 | READY 下 KB/内存序/浮点无需 x86；依赖分析保留其有效构建要求 |
| F10 | 排队后新提交/新基线 | Worker 和重试拒绝过期输入，不无限排队或使用新代码跑旧任务 |
| F11 | 运行中更新源码 | 始终读取原快照；结果仅按旧身份保存，不成为新 head 结果或推动旧链 |
| F12 | KB→普通报告 | 固定确认者、参数和基线；报告必含本链 KB，其他来源只取同基线有效项 |
| F13 | KB→AI 报告 | 个人 REPORT_AI_REVIEW、固定源码/候选；不借用 admin，AI 确认问题默认待修复 |
| F14 | 合法零发现与失败 | 零发现可空报告；KB失败不借旧结果，报告失败不回滚基线，不静默改模式 |
| F15 | 配置预检 | 无可用参数/个人模型配置时确认整体拒绝；配置成功不伪造运行成功 |
| F16 | 链重投/重启 | 事务后投递失败可恢复，同 chain+step 仅一个有效任务，actor不变 |
| F17 | 链恢复/过期 | 临时编辑可 BLOCKED；同身份可恢复；新head/新base/人工报告冲突 SUPERSEDED |
| F18 | 甲链被乙请求恢复 | 拒绝使用甲配置；乙独立触发任务使用乙自己的个人作用域 |
| F19 | 确认与发布并发 | expected head/base/version 竞争仅一方成功，冲突有明确409且无半更新 |
| F20 | 幂等 | 同键同体原结果，同键异体409；不重复提交、revision、事件或链 |
| F21 | AI租约与双仓映射 | 旧attempt/错项目/任意SHA/失效报告/篡改运行基线拒绝；独立运行仓库 source 树生成项目单父提交，不要求两仓共享祖先 |
| F22 | 发布前后崩溃 | DB前孤立对象不可见；DB后ref/广播失败可恢复；已发布对象不得清理 |
| F23 | 人工文件操作 | 多文件原子保存、hash校验、删除、新建、无变化；非法路径/重复目标/体积超限整单拒绝 |
| F24 | Git不可信内容 | .git包、hooks/filter/textconv、export-ignore/subst、LFS/gitlink、越界链接不执行或不静默丢内容 |
| F25 | 固定源码与diff | A→B/B→C/A→C；确认C后不变；多页、二进制、删除/重命名、过大和缺对象有明确事实 |
| F26 | 历史与下游 | 旧报告/确认/diff不漂移；新基线不继承旧源码人工决定；部署/构建验证只读确认基线 |
| F27 | SSE正常与恢复 | 三种源码事件、双语、空taskId、事务后广播、断线游标、重复/乱序处理依据齐全 |
| F28 | 横向纵向权限 | 他人项目/会话/提交/源码/diff/SSE/链不可越权；伪造actor/AI来源/服务器路径无效 |
| F29 | overview主线 | 待确认/编辑/恢复推荐assets；READY时既有报告优先及非空/空确认清单规则不回退 |
| F30 | 旧项目初始化 | 固定Git/ARCHIVE成功、失败不动旧数据、重复恢复；旧报告列表/详情保持可读 |
| F31 | JaCoCo门禁反例 | 无exec、空/缺XML、未加载源码、低行/分支任一项失败；不得沿用旧报告 |
| F32 | 完整Compose | 全量构建、所有默认服务一次启动健康、日志无异常，代表性业务流程贯通 |
| F33 | 大快照继承SQL | 828条复核项、manifest逻辑JSON至少52.8MB；原SQL与轻量SQL同输入对照，轻量路径不访问manifest/补算展示证据，人工判定等价 |
| F34 | 完整readiness性能 | READY且存在可继承当前报告，冷启动首请求与预热后20次串行请求分别记录，完整计数且不会30秒超时；不是门禁提前返回或缓存掩盖 |
| F35 | 预览/创建/展示回归 | readiness计数、预览及实际生成继承一致；人工条目和双语说明不缺失；列表/详情/确认/导出展示证据与版本不变 |
| F36 | 超旧限额合法AI输入 | 至少一项完整证据超过256KiB、实际应复核证据合计超过16MiB，828项/多批均被覆盖；导航缩略不改变原始hash与内容 |
| F37 | 公共证据与按需读取 | 同run公共证据只存一次，跨run身份不混；大标量/中文UTF-8/超长行无损分页，hasMore可遍历，不依赖一次cat全集 |
| F38 | 中途恢复 | 完成若干批后注入临时故障/Worker重启，仅未完成批再调用Agent；预算跨attempt，输入/配置/协议变化隔离检查点 |
| F39 | 真配额与不可重试 | 精确边界、+1、条数、空间、输出及累计时长超限诊断正确；确定性错误一次终态，重复消息不再执行，不能变HANDLER_FAILED |
| F40 | 文件隔离与非法输入 | 缺页/hash变更/越界引用/路径攻击被拒绝；输入只读、输出可写；丢失/重复/未知结果不发布完整成功 |
| F41 | 资格与历史语义 | 资源预检UNKNOWN/已知超限不展开大快照，配置状态不混；STANDARD可独立生成，STALE/currentReport/currentFixList规则不放宽 |
| F42 | 既有迁移输入 | 全部可投影扫描项进入适配，不按复核状态/确认清单过滤；人工项跳过；solver/事实过滤/去重计数可解释；双轨ID不混，缺KB结果不得另加硬前置 |
| F43 | 真实迁移发布 | 从有效报告和固定A启动，运行仓库R与A无共同祖先仍正确发布B；只含source树，base=A/head=B；个人AI_MIGRATION与后续REPORT_AI_REVIEW分离 |
| F44 | marker及部分失败 | 空marker/失败/取消有历史但无项目提交；agent-finish后校验失败不发布；合法部分成功保留PENDING，无变化无提交事件 |
| F45 | 回滚与历史 | 已发布B hard回滚追加C、基线不动；后续人工D导致回滚冲突；soft/working-tree不改项目生效状态；三制品版本/历史ref可读/幂等及崩溃恢复 |
| F46 | 第五来源与继承 | 输入/结果revision及发布映射正确；确认B后只以RESULT_PROVENANCE追溯，不把旧MIGRATED扣减新扫描风险；四类候选不重复，历史快照不变 |
| F47 | 投影并发与协调 | 迁移回写推进版本，preview/create/chain/publish检测冲突；旧attempt不覆盖；回写失败记录可恢复，未协调结果不当作可信来源 |
| F48 | 新轻量调用点 | 大快照下迁移资格计数、冻结及复检不提取displayEvidence；同源码状态标量/人工内容/迁移必要证据等价；持久报告已STALE但CURRENT标记仍在时拒绝 |
| F49 | 动态执行器隔离 | 本次独立executor镜像/专用宿主目录；API/Worker/daemon映射一致；executor无项目repo/其他run/socket/他人密钥访问，输入不可篡改 |
| F50 | 执行器恢复与清理 | 真实容器本地模型完成迁移；中断/重试不覆盖运行source，取消释放租约；资源限制生效，只清理当前验收标签容器，旧attempt无发布权 |

F13 使用本地可控模型验证报告协议，不声称真实模型效果。F43/F49/F50 必须通过已有迁移 API→Worker→实际执行器→结果校验→项目发布完整链；内部适配器用于异常注入，不能替代真实容器路径，不新增公开调试端点。断言业务状态、对象引用、任务/事件数量及恢复，不只验证方法调用。

## 2. 单元测试与覆盖率

按模块依次完成 source/存储 → ai/migration/修复发布/执行器 → 门禁/报告 → 任务链/SSE/推荐；每步维护正常、边界和异常单元测试。PR #31 后 backend/Dockerfile 的测试依赖及运行层已有 Git；验证可用性和版本，不重复提出安装缺失依赖，不在宿主机执行夹具。

从仓库根目录执行当前支持的命令（容器名已有占用时使用本次唯一后缀，禁止删除已有部署资源）：

```powershell
docker build --target unit-test -t rvport-source-baseline-unit:local -f backend/Dockerfile .
docker run --name rvport-source-baseline-unit --memory=6g --cpus=2 -e MAVEN_OPTS=-Xmx1536m rvport-source-baseline-unit:local
docker cp rvport-source-baseline-unit:/workspace/backend/target/surefire-reports ./.migration-reports/source-baseline/unit-reports
docker cp rvport-source-baseline-unit:/workspace/backend/target/jacoco.exec ./.migration-reports/source-baseline/jacoco.exec
docker cp rvport-source-baseline-unit:/workspace/backend/target/site/jacoco ./.migration-reports/source-baseline/jacoco
```

unit-test 入口执行 `mvn -B ... clean verify`。镜像必须包含当前源码，记录 Git HEAD、未提交变更摘要、镜像ID、容器退出码、实际命令和报告时间，不能以旧镜像/旧 target 为验收。输出目录需预先建立，构建并发按模块限制；完整构建使用并行度1，测试6GiB/2CPU，执行峰值超限须有诊断而非删除测试。

保留现有 JaCoCo BUNDLE/PACKAGE/已有 CLASS 门槛，新增受影响类门禁：整体及受影响 source、source/runtime、source/deploy、analysis、kb、dependency、report/review、workflow、project、task/worker、ai/migration、ai/migration/executor 等实际修改包的 LINE 和 BRANCH 均至少90%。最终报告按真实改动列出包/类，不漏算新类或未加载代码。只有 jOOQ 等确由工具生成的代码、第三方依赖可按既有规则排除并解释；自有业务不可排除。无分支类报告“无可测分支”，模块有分支时仍按实际计数验收。

除了 Maven 比例门槛，还必须检查本次 exec/XML 存在、非空、含全部应统计类与实际执行计数。以隔离复制件删除exec/XML、置空计数、注入低覆盖计数运行门禁反例并验证非零退出，不修改正式通过报告。若新增/修改后端 Python 或验收门禁脚本，同步维护其单元测试，使用已有 Python coverage 统计全部自有资源脚本并独立检查行/分支90%，不得以 Java 覆盖率替代。

## 3. 独立完整 Compose

实施时在后端测试/验收目录提供专用 Compose override 与测试夹具；仅扩展隔离参数，不修改根 Compose 或工具代码，不新增产品基础设施。用独立 env 文件，不读取真实 `.env`；项目名建议 `rvport-source-baseline-acceptance`，所有端口、网络、命名卷、镜像 tag、测试账号均独立。根 Compose 的网络是 external，须显式创建本项目专用网络，不能复用 rvport-infra。

运行前解析最终 `docker compose config`，审查所有 volume/name/network/bind/env/端口；禁止连接既有 PostgreSQL、Redis、RabbitMQ、MinIO 或真实 SSH。使用 Docker 内生成的本地 Git 仓库/压缩包与模拟执行夹具，不发起真实SSH部署。资源上限覆盖所有默认服务；源码/runtime 数据在专用 volume，共享给本次API/Worker，不共享已有实例。

PR #31 还引入宿主 bind 与动态执行器：必须覆盖 RVPORT_AI_WORKSPACE_HOST_DIR，绝不沿用默认共享目录；执行器使用独立网络、本次镜像tag、CPU/内存/进程上限和验收归属标签。检查实际 docker inspect 的 Mounts、网络和身份，Worker 的 Docker socket 不能继续挂入执行器，后者不得访问项目仓库或其他 run。技能按现有镜像交付规范，不建技能卷/远程更新。容器清理按确切ID+归属标签，不做全局名称匹配删除。

在默认服务完整构建之外，单独从根以 `docker build -f backend/executor/Dockerfile -t rvport-source-baseline-executor:acceptance .` 构建当前执行器；实际构建参数须展开记录，SKILLS_REVISION 显式固定已核验完整 SHA，不使用默认远端 HEAD；技能构建期获取沿用现有方式，运行时不连接技能仓库，配置 Worker 使用该专用tag并记录镜像ID。真实执行器加隔离本地模型夹具验证 F43/F49/F50；默认服务启动健康不等于动态执行器已验收。跨容器路径必须指向同一专用宿主对象，并验证修改运行 source 不能污染原 baseline 或项目仓库。

验收记录中写出实际的 `--env-file`、`-p`、`-f` 参数。最终必须从仓库根对根 `docker-compose.yml` 加专用 override 完整执行 `docker compose --parallel 1 ... build`，并用**一次** `docker compose ... up -d --wait` 启动全部默认服务。此处省略号表示实施时实际生成的隔离配置参数，不是可直接执行的命令；验收记录必须展开为完整命令。不以仅起 backend/worker 代替完整验收。

检查默认服务健康、API/Worker 首次注册、日志、持久卷对象可读性，执行 F01–F30 中代表性 HTTP/SSE 主流程及故障恢复。源码管理摘要不包含 diff，独立 diff 可用，确认链创建及完成可追踪。前端只使用现有镜像构建结果，不修改页面且不宣称旧页面已适配新接口；代表性新业务通过已有授权 HTTP→Worker→真实执行器验证，异常注入才使用内部适配器。

退出时仅对本次明确标记的资源清理；证据输出可放 `.migration-reports/source-baseline/`，不得提交凭据、运行数据、完整敏感日志或该目录。change 中的验证摘要仅保留脱敏命令、结果、覆盖率数字、统计范围和报告位置。

## 4. 大快照性能专项

用户诊断记录的40.606秒/1.602毫秒是既有环境SQL对比，不作为本 change 的实际验证结果，也不要求其他硬件复现完全相同数字。仅在本次独立数据库生成合成数据，禁止复制用户实例的报告正文、凭据或生产数据库。逻辑JSON大小以 octet_length(manifest::text) 记录，同时记录 pg_column_size、TOAST/压缩方式、PostgreSQL版本、CPU/内存限额，不能用大量重复字符制造高度可压缩的虚假大数据。

夹具至少828条，涵盖SCANNER/MANUAL、不同review_state、全部hasManualDecision来源及负例；manifest展示证据按真实层级和条目ID关联，使用确定性生成且具有不同内容的数据。提供当前有效分析、源码manifest、同源码的基准报告/草稿与个人配置夹具，确保执行到继承查询而不是被新源码门禁或无报告分支短路。

对原查询和新投影执行 EXPLAIN (ANALYZE, BUFFERS)，设置隔离会话 statement_timeout 防止失控并如实记录超时。对比人工判定与继承字段/输出，不只比较行数；检查新SQL无report manifest提取，并检查Java路径没有完整manifest加载或ReasonDescriptionResolver补算。索引建议须由执行计划支持，不为本次优化无依据增加索引。

建议本地验收资源固定 PostgreSQL 2CPU/4GiB、API 2CPU/4GiB，记录最终实际配置。验收门槛：预热一次后20次串行请求，轻量继承SQL p95不超过1秒、完整readiness HTTP p95不超过5秒且每次均小于30秒；首个未预热应用请求单独记录并要求小于30秒。标准HTTP请求必须完整读取并校验响应，计入服务端序列化，不仅记录数据库时间。创建请求另记录锁内耗时并断言只创建预期任务，不能重复20次生成报告污染计数。

上述性能回归独立于90%单元覆盖率；若SQL已改善但整条接口仍慢，必须继续定位剩余耗时、报告阻塞原因，不能凭1条SQL快而标记接口通过。原展示查询若仍慢需记录现状，本项不扩大为所有报告页面性能重构。验收报告包含源码版本、命令、夹具大小、计划、每次耗时及p95计算方式，保留未经截断的本地证据。

F48 同样对 AiMigrationReportSource 的资格计数、冻结条目、执行复检分别记录 SQL/服务耗时；轻量查询预热20次 p95≤1秒，资格完整HTTP p95≤5秒且每次<30秒。迁移创建另记事务锁内耗时并验证幂等，仅创建预期任务；不得20次真正调用模型。夹具必须含迁移状态及结果版本、不同人工决定和可投影/跳过项；不能用零可投影项或 STALE 提前拒绝冒充性能达标。真实 STALE 拒绝另设负例。

## 5. Agent 大数据量专项

单独生成AI执行夹具，不能假定52.8MB报告manifest就等于52.8MB待AI复核证据。记录原manifest逻辑大小、被选中的完整证据字节、公共事实去重前后字节、索引页/最大读取响应、实际物化/输出大小和应复核ID。F36至少828项，单条建议1MiB、总原始证据至少32MiB（另含重复公共信息），采用有差异的可复验内容；配额内应完整处理，不能因旧256KiB/16MiB失败。

测试分层：单元验证规划/分块/重组/引用/重试语义；Docker内执行受控Agent适配器，经真实文件读取入口逐页访问夹具，给出可确定的全量合法结果，验证后端协议、沙箱和恢复。适配器不得把完整内容预先塞进一条返回或跳过读取；应记录调用/分页轨迹、hash核对与每批结果ID。使用实际已安装Agent CLI加本地兼容模型服务夹具验证启动、文件访问及返回协议，模型响应夹具按支持的Agent工具协议要求分段读取；若仅能运行受控适配器，必须标注真实CLI集成尚未验收，不冒充真实Agent执行成功。无需真实外部模型/密钥，不以模拟结论证明真实模型审计效果，不修改CLI工具源码。

默认资源模型按设计验证：Worker内存不超过既定验收容器限额，在2CPU/4GiB下无OOM，记录Java堆/RSS/磁盘峰值、批次数、Agent调用数和处理时长；不同大小样本比较公共数据不随项数重复物化，恢复不再调用已完成批次。一次物化空间足够并不代表堆足够，禁止整块序列化多个manifest副本或逐批全量复制源码来满足表面文件协议。

真实1GiB配额边界可在独立测试使用缩小的配置值验证同一计量逻辑，且明确记录测试值，不能把小夹具冒称1GiB压测；另按默认配置运行F36成功样本。时间边界用可控时钟/本地模型延迟，输出边界用有界生成器；每种确定性失败断言API/任务/报告诊断、attempt数、模型调用数与消息重投后仍为终态。检查已验证批次数保留，但没有完整报告发布，技术失败没有生成伪造证据不足。

所有新增后端读取/验收辅助代码同步维护单元测试，Java与Python（若使用）的整体/受影响模块行分支90%门槛均保留。验收报告明确真实CLI、本地模型夹具与受控适配器各自覆盖层级，记录v1在途任务恢复、v1/v2检查点隔离、个人配置归属和原固定源码读取。

## 6. 完成条件

所有任务完成、单测与整体/模块行分支门槛通过、实际采集与缺失门禁反例通过、完整 Compose 和矩阵验收完成后，才具备 sync/archive 条件。失败、阻塞和未执行须明确列出，不能预先勾选。此计划不授权部署、推送或修改远程环境。
