# 已确认清单的人工修复设计

## 清单身份与操作

人工入口先查项目的当前评估，核对报告所属源码、当前基线、报告标识和草稿版本。服务端明确确认当前清单为空时，提供「前往构建验证」。非空时按报告及确认标识请求待修项，详情可用于当前流程、报告、确认标识、版本及条目总数一致后，显示只读证据和「提交修复后的源码」。选中依赖分析产生的条目时，可从该条目的详情进入依赖分析。

尚未确认或已失效时返回结果评估。读取失败时可重试。人工修复由用户在本地完成，无需模型或运行记录。

## 版本与结果

用户按清单修改本地源码，在源码管理提交 ZIP 或同步 Git。项目已有基线 A 时，发布候选 B 后仍以 A 为当前基线。显式确认 B 时可选择仅确认，或确认后复扫并生成报告。构建验证独立读取服务端当前基线和就绪条件。清单入口跳转不会自动发起构建。

历史清单按原报告和确认标识只读回看。B 的新报告描述 B 的发现，原清单保留 A 的复核结论。跨版本逐项认定某条问题已解决，需要有明确的条目关联和复核结论；本流程不写入此类结论。

## 历史预览依据

早期范围、执行和结果三段交互使用本地异步替身，回退只影响预览。预览证据见[验证记录](preview-verification.md)。

参考版本：`zte-riscv/rvport-web@fe913a7b859622fd0088e650f3ca4f93e18180d6`。主要入口：

- [迁移页面及流消费](https://github.com/zte-riscv/rvport-web/blob/fe913a7b859622fd0088e650f3ca4f93e18180d6/frontend/src/app/codemig-project-migrate-view/codemig-project-migrate-view.component.ts)：`check`、`queryAI`、`_consumeAgentStream`、保存、历史、停止和继续。
- [Agent 输出转换](https://github.com/zte-riscv/rvport-web/blob/fe913a7b859622fd0088e650f3ca4f93e18180d6/server/plugin/codemig/ai_assistant/analysis_stream_event.py)：将工具调用等转换为文本和折叠块。
- [服务端执行及收尾](https://github.com/zte-riscv/rvport-web/blob/fe913a7b859622fd0088e650f3ca4f93e18180d6/server/plugin/codemig/ai_assistant/query_ai_handler.py)：项目输入、Agent 进程、执行流、Git 标记、中间产物和重新扫描。

### 三阶段 UI 预览（2026-11-19）

当时以轻量阶段导航串联范围、Agent 执行和结果。范围页主栏按文件展开问题，右栏集中展示本次范围、配置状态和主操作。执行页沿用相同结构，将主栏切换为活动记录，突出当前动作并直接展示当前执行说明；已结束动作详情可折叠。结果页将模型入口、记录回看及重跑收敛为工具栏，文件与差异形成双栏，问题证据及修复说明归入差异前的说明区，回退采用轻量操作。

采用现有主题和语义标题 mixin，不新增调色板或全局样式。紧凑桌面使用 1199px 断点压缩侧栏和间距；未新增移动端专用布局。阶段标识同时提供文字与 aria-current，文件选择、折叠和按钮支持可见焦点，加载动效遵循 reduced-motion。
