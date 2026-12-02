# 第五步：固定源码选区人工补充

2026-11-23。按当前接口实现，不修改后端源码、默认部署或默认数据库，不提交、推送或归档。

## 实现与接口边界

- 复用 Monaco 的只读源码选区、选区下方“添加待修复项”和内联表单；填写问题描述、修复原因，各自必填、最多 4000 字。原生选区、光标行高亮、GitHub Light 主题和问题状态底色保持。
- 提交 `POST /api/reports/{reportId}/review-items`，包含选区打开时的 `expectedVersion`、`fileKey`、`sourceContentHash`、绝对行号、UTF-16 列范围和两个说明字段；终点不包含在选区内。不提交 `code`、`snippet` 或浏览器构造的源码；片段和片段 hash 由后端从报告固定制品提取。
- Monaco 选区是当前分段的局部坐标，使用固定 context 的 `startLine` 转换成文件绝对行号。保留选中内容的前后空白，不以 `trim()` 后的预览误导选区；纯空白选区不开放入口。
- 本地检查非空、正整数边界、范围顺序、当前分段范围、UTF-16 代理对边界、1000 行和 128 KiB 上限；选中文字须与固定 context 中对应范围一致。分段内选择受当前最多 500 行的可见范围限制，不伪造跨段选区。
- hash 缺失、版本/文件不匹配、空文件、不可读、加载中、只读及其他写入尚未确认时，不开放新增。切换文件、分段或问题导航后旧选区表单失效，不能把旧范围提交到新文件。
- 人工补充与第四步复核共用写入锁、幂等键和冲突处理。网络结果不明时只重放原请求；409 刷新草稿和源码，提示重新选择，不静默改成新 hash 或新版本再提交。
- 保存后使用服务端返回的条目 ID 自动选择详情与源码定位，并刷新列表、目录、标记和全局统计；条目来源为人工补充、状态为待修复，含后端生成的中英文字段和 ADD 审计。筛选条件保留；原生清单确认仍禁用，留第六步。

## 编辑器取消异常修复

真实浏览器复现：选区后立即切换分段，Monaco `WordHighlighter.dispose` 取消延迟任务时产生未处理的 `Canceled`。当前只读真实报告视图设置 `occurrencesHighlight: off`，关闭异步符号出现位置查询；预览视图保留 `singleFile`。这不关闭文本选区、光标行高亮或问题标记。修复后完整重跑未捕获页面异常，没有全局吞掉异常或从验收中滤掉该错误。

## Docker 检查

编译、测试、格式化和依赖操作全部在独立 Docker 容器内执行。镜像 `rvport-frontend-check:scan-draft-fix`，绑定当前源码、网络关闭、2 CPU、3 GiB 内存。

```sh
docker run --rm --cpus=2 --memory=3g --network none \
  -v /Users/dh/Desktop/ISCAS/RvPort/frontend/src:/app/src \
  -w /app rvport-frontend-check:scan-draft-fix sh -c '
  pnpm test \
    src/pages/project-detail/StageDrawer/AssessmentReport/manualSourceSelection.test.ts \
    src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentReviewActions.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/useAssessmentReviewBrowser.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentReviewBrowser.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentSourceEditor.appearance.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentSourceEditor.test.ts \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/ReviewItemHistory.test.tsx \
    src/pages/project-detail/StageDrawer/AssessmentReport/components/AssessmentGenerationPanel.test.tsx &&
  pnpm typecheck && pnpm lint && pnpm build'
```

8 个文件、100 项普通单测通过；类型检查、lint、生产构建通过。构建仍提示部分 chunk 超过 500 kB。日志 `/tmp/rvport-step5-final-check.log`。覆盖分段坐标、UTF-16 非 BMP 字符和代理对截断、前后空白、终点不含、空白/空范围/越界/过大内容、字段边界、只读、hash 冲突、人工 POST 同键重试，以及第四步复核与编辑器回归。

本轮没有重跑完整前端普通单测；第三步的历史页 5 项既有失败仍保留，不宣称整仓门禁通过。前端覆盖率按当前约定暂不验收；后端未修改，不执行新的后端覆盖率统计。完整 Compose 构建和全部默认服务一次启动仍留第七步。

## 独立真实接口与浏览器验收

仅复用独立项目 `rvport-assessment-step1-1120` 的后端、数据库及网络 `rvport-assessment-step1-1120-infra`，临时容器 `rvport-assessment-step5-browser` 运行当前源码 Vite/Chromium，代理 `http://backend:8080`。默认 8080 与默认数据库未操作；浏览器和 playwright-core 只临时安装在测试容器。

报告 `532a05d4-2cc0-426b-ae4c-d796edd9ae94` 的固定源码是第三步上传的显式测试归档，已有发现条目为显式夹具，不作为真实扫描或 AI 证据。本次人工条目通过真实 API 创建并持久化，不直接插入数据库。调试重跑留下的条目只存在于该独立测试报告；每轮断言以运行前的服务端人工条目数为基线，不冒充干净数据库。

浏览器通过以下 8 组检查：

1. Monaco 空选区不出现新增入口；表单缺少描述或原因时不发 POST。
2. 第 3 段真实选区，核对提交的绝对行号和列、报告固定 hash；服务端保存片段与 Monaco 原选区一致，来源 MANUAL、状态 TO_FIX、ADD 审计恰好一次。
3. 拦截一次请求使 hash 陈旧，真实后端返回 409，数量不增加，页面重新读取并要求重新选区；未修改固定制品。
4. 源码冲突后关闭旧选区，问题描述和修复原因保留在当前文件的组件草稿中；重新选择有效范围后仍可继续使用，不写入 localStorage，也不自动使用旧范围重提。
5. 后端已成功但浏览器丢失 POST 响应，原键原体重放只新增一次。
6. 同键重放成功后按文件保存标记清空已保存草稿，下一次新选区不会误用上次的描述和原因。
7. 二进制文件及空文件不开放新增入口。
8. 页面重载后通过真实详情核对条目、位置、片段仍存在。保存、表单与 1280/1440/1920 宽度截图已导出，人工查看 1440 表单截图；最终页面异常数组为空。

另外 11 个真实 HTTP 检查点通过：描述/原因空白及超长返回 400 `REPORT_REQUEST_INVALID`；空范围、零列、文件越界返回 400 `SOURCE_SELECTION_INVALID`；1001 行范围返回 400 `SOURCE_SELECTION_TOO_LARGE`；hash 失效和不可读文件分别返回 409 `SOURCE_CONTENT_CHANGED`、`SOURCE_CONTEXT_UNAVAILABLE`；选择文件最后一行至尾随换行，以及原零发现文件选区均成功保存。非 BMP 字符与 UTF-16 代理对截断由单元测试验证，未声称当前 ASCII 固定测试归档提供了真实 Unicode API 证据。

私有脚本、响应、日志、截图导出至根 `.migration-reports/assessment-step5-20261123/`。临时浏览器验收结束后删除；独立后端服务和数据卷保留。下一步为第六步确认清单与历史，不扩展修复执行。
