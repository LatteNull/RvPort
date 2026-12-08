# 规范同步与归档记录

日期：2026-12-08（Asia/Hong_Kong）。

用户已授权同步并归档 `redesign-floating-point-cross-architecture-comparison`。操作位于浮点精度扫描器的独立 OpenSpec 根，任务为 39/39 完成，proposal、design、specs、tasks 均已就绪。

## 规范同步

同步 8 个 capability，共新增 16 条要求、修改 8 条要求：

- compilation-context-ingestion：双端配置与输入校验，明确旧输入契约的模式范围。
- cross-architecture-numerical-comparison：新增主规范，包含职责、选择、配对、数值差异、精度合同和后端交接。
- floating-point-risk-detection：新模式规则集合及旧规则适用范围。
- scanner-analysis-cache：双端依赖身份、合同重算与缓存隔离。
- scanner-io-contract：schema 2.0、结果扩展、双端位置与抑制合同。
- scanner-quality-gates：真实双端语料、单元覆盖率、性能和安装包验收。
- scanner-runtime-foundation：统一预算、局部失败与模式专属 registry。
- shared-bitcode-artifact-consumption：双端 BC 身份、能力与 AST 分母。

8 条修改均只在既有要求前增加模式范围说明，保留原正文和场景；逐项比对确认所有新增/修改内容与 delta 一致，其余主规范要求未改变。

## 验证与范围

在工具根执行：

```powershell
openspec validate --specs --strict
openspec validate redesign-floating-point-cross-architecture-comparison --strict
git -c core.safecrlf=false diff --check -- openspec/specs
```

结果：14/14 主规范严格校验通过，变更严格校验通过，空白检查通过。归档保留完整任务、delta、设计、`.openspec.yaml` 和实施验收记录。

本阶段仅修改规范文档并移动归档目录，不修改运行代码，不重新执行编译、单元测试或覆盖率；历史实施验证的日期、命令、结果和限制见 [实施验收记录](implementation-evidence.md)，不将历史报告声称为本日重跑结果。

后端产品切换到双端协议仍由独立后端变更负责。本工具 OpenSpec 流程结束；本次未提交或推送 Git 变更。
