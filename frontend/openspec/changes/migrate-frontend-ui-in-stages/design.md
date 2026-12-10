# 前端 UI 分阶段迁移设计

## Context

现有工作区的[提交差异](../../../src/pages/project-detail/StageDrawer/Assets/components/SourceCommitChanges.tsx)与[迁移文件审阅](../../../src/pages/project-detail/MigrationRun/components/FileReview.tsx)已经汇入 [PatchView](../../../src/pages/project-detail/components/PatchView/index.tsx)。[Web IDE](../../../src/pages/project-detail/MigrationRun/components/MigrationEditor.tsx)另行比较编辑前后的全文。前两处可能只有服务端返回的变更块，全文比较则持有原文和草稿，这两种输入需要分别处理。

[源码路径树](../../../src/pages/project-detail/components/SourceDirectory/SourcePathTree.tsx)接收已知路径。[评估目录](../../../src/pages/project-detail/StageDrawer/AssessmentReport/components/ReviewSourceTree.tsx)按服务端目录键读取子项，每页 50 个，支持独立搜索。它们可以共用树控件，查询和翻页仍由页面负责。

[静态代码块](../../../src/components/LogCodeBlock/index.tsx)已有异步分词和失败时显示原文的路径。[任务日志](../../../src/pages/project-detail/StageDrawer/components/TaskLogPanel.tsx)则管理持续追加的输出。当前规范分别为迁移审阅和 Finding 原始 JSON 指定了 Monaco 差异与 CodeMirror；本次在对应能力下修改这两条约定。

## Goals / Non-Goals

让提交差异、迁移审阅与草稿预览共用一套差异交互，让文件目录共用一套选择和键盘交互。编辑、阅读、查看日志各自使用适合其数据量和操作方式的组件。后端 Git 协议、保存流程、制品下载和运行历史身份维持现有契约。业务分类树、工作流图、行内文件名及哈希保留各自语义。

## Decisions

**迁移记录的层次。** shadcn 用 Message Scroller 管理整条记录的阅读位置，Message 表示一个回合，Trace 展示该回合里的动作，Code Block 承载单次动作的代码、命令或输出。RvPort 按这四层分配职责：[RunActivity](../../../src/pages/project-detail/MigrationRun/components/RunActivity.tsx) 与 useActivityFollow 管理滚动和「回到最新」，MigrationTurns 按实际回合组织消息与动作，动作行和代码块各自处理展开与内容呈现。浏览旧回合时，后续到达的工具结果更新所属回合，保留当前阅读位置。普通构建记录沿用自身的事件分组，复用动作行和输出块即可。参考 [shadcn 官方组合说明](https://ui.shadcn.com/docs/changelog/2026-10-ai-elements#building-agentic-interfaces)。

官方还提供 Bubble 表达用户输入、Marker 放置回合间说明、Attachment 展示随消息提供的文件、Questionnaire 收集继续执行所需的答复。当前迁移记录只读，已有任务输入、阶段标题和制品入口分别承担相关展示。交互式提问需要单独的任务暂停与恢复协议，列在本次范围之外。

**执行记录。** [迁移回合](../../../src/pages/project-detail/MigrationRun/components/MigrationTurns.tsx)按工具调用编号更新原动作，[普通阶段](../../../src/pages/project-detail/StageDrawer/components/StageExecution.tsx)已有事件分组。两处复用动作行的呈现与键盘交互，保留各自的分组、事件顺序和流式更新逻辑。行内显示动作、目标和真实状态；失败原因在收起时仍可读。有详情的动作支持展开或打开既有预览，无详情的动作显示为普通文本。文件改动的增删数取自可信统计。交互参考 [shadcn Trace](https://ui.shadcn.com/docs/components/base/trace)。

**单次调用详情。** 将现有 LogCodeBlock 的调用方接入共享 Code Block，提供可选标题、复制和换行操作。Shell 卡顶部标明 Shell 并提供「复制命令」，正文分开显示命令及输出，底部在有结果时展示实际退出码。复制使用允许展示的命令原文，保留引号、换行及命令自身的美元符号，排除界面生成的提示符。文件读取复用对应语言的代码块或已有 Markdown 预览。完整日志仍由 TaskLogPanel 按现行入口条件打开；AI 迁移保留失败、取消、超时或回放异常时的诊断入口。此次沿用现有日志渲染器，替换日志库须另有长日志实测依据。交互参考 [shadcn Code Block](https://ui.shadcn.com/docs/components/base/code-block)。

| 场景 | 页面与适配方式 |
| --- | --- |
| 服务端差异 | 在现有 PatchView 边界接入 Pierre Diffs。以项目、比较范围和文件键标识一次读取。按服务端 hunk 的双侧起始行展示已知上下文，合并下一页时保留断点及已读位置。分别呈现重命名、二进制、超限、空补丁和读取失败。 |
| 全文差异 | Web IDE 以原文和内存草稿交给 Diffs 比较；切回 Monaco 时恢复该文件的未保存内容。在存在可靠行号映射时定位至同一侧、同一路径的源码行。 |
| 执行记录里的补丁 | 对有文件、变更块和可信边界的补丁复用差异视图。截断、解析失败和普通 Shell 输出保留原始文本及现有展开、下载或重试入口。 |
| 文件导航 | 由 Pierre Trees 呈现路径、展开、选中和键盘焦点；页面维护真实文件键、状态徽标、问题数及独立的业务入口。评估树仅提交已加载的节点，展开目录时保留原有查询，搜索结果可命中尚未展开的文件。 |
| 源码与脚本 | 使用现有 MonacoEditor 编辑源码或选择证据行。使用 CodeMirrorEditor 编辑表单中的任务脚本，保留语言、换行、禁用、校验和提交值。 |
| 静态内容 | 使用共享 Code Block 展示扫描和评估的孤立片段、Markdown 围栏、报告代码、配置样例、多行命令及格式化 JSON；报告正文仍走 Markdown。先显示可复制的原文。需要高亮时按显式语言或已有文件名映射异步加载 Shiki 及对应语法，同一语言复用已加载资源。纯文本、未知语言和超出高亮阈值的内容直接展示。加载失败时保留原文。行号独立于可复制正文。 |
| 日志 | 完整输出由 TaskLogPanel 处理，保留流选择、历史分页和自动跟随。紧凑执行卡复用文本容器，命令、stdout/stderr 和退出状态分开；已有 ANSI 颜色由文本处理层解析，不将工具输出作为 HTML 执行。 |

**交互样例与发布范围。** 使用隔离的开发样例和测试夹具验证所选稳定版本公开的能力。差异样例覆盖统一/并排、行级定位、上下文展开、折行和大文件；树样例覆盖搜索、键盘、选择、状态装饰和大量路径。分别记录支持程度、适配成本和页面采用项。首轮产品按既有读写权限提供阅读、导航与预览。诸如改名、拖放写入、持久评论需有对应产品流程和服务端契约后另行决定。

**新增组件与已有页面的边界。** 新组件的属性和事件使用业务数据、React 或 DOM 类型。已有表单和抽屉若使用 antd 专有类型，由调用方完成转换。新组件及其共享封装可独立运行，无需 antd 组件、Provider 或全局样式。

**样式和资源。** RvPort 主题为新组件提供独立默认值。旧页面可在宿主层映射主题；新组件自身不读取 `--ant-*` 或覆盖 `.ant-*`。从 RvPort 主题取等宽字体、字号、行高、缩进、背景、边框、焦点和语义色；分别映射到 Monaco 选项、CodeMirror 主题、静态代码 CSS 和 Pierre 的公开主题接口。增删行保留符号或文字提示。宽屏支持并排审阅，窄屏以统一视图阅读。差异、树、编辑器和静态高亮在首次需要时加载，Diffs 的语法着色资源走独立加载路径。保持服务端分页，避免把整份仓库或持续增长的日志送去全量分词。

## Risks / Trade-offs

- 不连续 hunk、分页截断和文件末尾换行信息会影响定位。用带真实行号和缺失区间的夹具核对两侧；无法可靠表示的输入回到原文并标明原因。
- 目录路径可能随重命名改变，评估搜索与目录页也可能返回同一文件。业务身份用服务端键，显示路径仅用于呈现；跨提交或报告切换时隔离请求和选择。
- 新渲染器引入独立脚本和语言资源。保留迁移前基线，在相同数据和浏览器下对比冷加载、首屏可读时间、滚动和更新耗时。按实际结果选择虚拟化、分片或纯文本回退策略。
- 不同分词器的语法分类有差异。验收核对代码尺寸、对齐、焦点与增删含义，允许个别语法 token 的着色细节不同。

## Migration Plan

本次交付以代码视图和执行记录的任务清单为准。它们可嵌入现有 antd 页面、表单与抽屉。后续按模块替换已有页面的表单、表格、弹窗和抽屉，逐模块验证既有业务流程。最后一个调用方迁移后，清理应用入口配置、旧主题映射、样式与测试引用，移除前端 antd 直接依赖并更新锁文件。此收尾步骤归属后续阶段。

先固定旧入口的行为测试和性能基线，再建立样例及共享主题。依次替换差异、目录、静态块和表单入口，每步用实际调用方验证。静态块迁移需核对特殊文件名与扩展名映射、Markdown 源文的 YAML 文件头与围栏内代码、原文复制和失败回退。所有静态入口通过后，在 Docker 中移除前端 highlight.js 直接依赖、更新锁文件，并清理旧分词代码及专用主题样式。保留当前工作区里已接入的功能及原有测试。回退可按入口恢复原渲染器，不需要迁移业务数据。

## Open Questions

分词阈值、是否默认显示行内词级差异、各页是否提供折行开关，在同一组样例测量后记录决定；已有功能、权限和数据完整性要求不依赖这些选择。
