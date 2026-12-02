# 结果评估接口核对

核对日期：2026-11-18。依据当前源码静态检查，未执行接口请求，不代表双方已确认契约。

| 能力               | 已有接口与语义                                                                                              | 缺口                                                                                             |
| ------------------ | ----------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| 创建报告           | `POST /api/projects/{projectId}/reports/evaluation`，请求 `sourceRevisionId`，返回包装后的 `TaskResponse`   | 后端 `ReportGenerateRequest` 不消费前端传递的 `useAiEnhancement`；服务仍检查 `INCLUDED_FINDINGS` |
| 恢复任务           | `GET /api/projects/{projectId}/reports/evaluation/latest` 返回领域 latest；前端已有项目事件刷新             | 截图工作台当前使用本地计时器和本地生成标记，未接到此事实来源                                     |
| 问题分页           | `GET /api/reports/{reportId}/inputs`，支持 page、pageSize（1–200）、keyword、inputType 和排序，返回分页结果 | 未提供人工复核状态筛选；不能根据一页结果推算全部状态统计                                         |
| 逐条／跨页批量复核 | 报告控制器未发现对应写入接口                                                                                | 需确定问题稳定 ID、状态枚举、报告及草稿版本、并发冲突和部分失败响应                              |
| 人工补充与最终确认 | 报告控制器未发现对应写入接口                                                                                | 需确定片段位置、版本、草稿持久化、确认快照和待复核阻断规则                                       |

已有接口通过 `RvPortUserPrincipal` 和项目访问校验处理权限；当前源码版本由项目 active source 或显式 sourceRevisionId 解析。无 active source 返回 `SOURCE_REVISION_ACTIVE_NOT_FOUND`，报告不存在返回 `REPORT_NOT_FOUND`，输入查询参数不合法返回 `REPORT_INPUT_QUERY_INVALID`。新增复核接口的错误码和请求响应尚未确认，不在前端猜测。

证据入口：后端 `ReportController`、`ReportGenerateRequest`、`ReportInputListRequest`、`ReportService`；前端 `src/api/project/assessment-report.ts`、`useAssessmentReportDrawer.ts`、`AssessmentWorkspace.tsx`。

## 后续接入说明

用户于 2026-11-18 确认本轮保留 Mock 数据，先完成七项前端体验。以上缺口不是本轮页面修改的阻塞条件，也不属于本轮验收通过声明。后续接口接入须单独确认契约和验证范围，本次未联系后端、未确认接口、未执行联调。
