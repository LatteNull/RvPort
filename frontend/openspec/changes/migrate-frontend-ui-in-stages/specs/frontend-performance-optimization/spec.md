## MODIFIED Requirements

### Requirement: Heavy editors load only when their interface is rendered

应用 SHALL 不在普通项目浏览或仅打开不含编辑器内容的 Drawer 视图时下载 CodeMirror 或 Monaco 的实现及语言资源；当用户进入需要编辑器的视图时，应用 SHALL 显示稳定的加载占位，并在资源就绪后保留既有编辑、只读、语言和行号行为。

#### Scenario: User browses without opening an editor

- **WHEN** 用户访问项目工作台或打开未渲染编辑器的 Drawer 视图
- **THEN** 应用 SHALL NOT 因此下载对应编辑器的实现和语言资源

#### Scenario: User enters an editor view

- **WHEN** 用户打开需要 Monaco 的源码视图或需要 CodeMirror 的脚本表单
- **THEN** 应用 SHALL 显示不造成明显布局跳动的加载状态
- **AND** 编辑器资源加载完成后 SHALL 呈现该视图原有的内容与交互能力

#### Scenario: 分别打开树、差异、静态片段和日志

- **WHEN** 用户打开只包含其中一种代码视图的页面
- **THEN** 应用 SHALL 按需加载该视图所用的实现及语言资源
- **AND** 只查看树或静态代码块 SHALL NOT 触发差异渲染器或编辑器的下载
- **AND** 持续追加的完整日志 SHALL NOT 触发对历史全文的重复语法高亮

#### Scenario: 从纯文本进入需要高亮的代码块

- **WHEN** 用户先查看纯文本命令输出，再打开需要高亮的代码块
- **THEN** 纯文本 Code Block SHALL NOT 触发 Shiki 引擎或语法资源下载
- **AND** 首次需要高亮时 SHALL 按需加载引擎及所需语言，后续同语言代码块 SHALL 复用已加载的资源
