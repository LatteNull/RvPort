# add-ai-migration-verification Design

唯一 OpenSpec 根是 `backend`。本设计不复述决策正文，逐条引用完整设计文档：

- 设计全文（含决策 D5–D8、合同基线、数据模型、组件、风险表）：`docs/superpowers/specs/2026-12-07-ai-migration-verify-backend-design.md`
- 技能侧合同（riscv-verify 平台运行模式的激活判定、工作区布局、离线与输出合同、verify_result.json schema）：`docs/superpowers/specs/2026-12-06-riscv-verify-platform-mode-design.md` §5
- 实测证据（T1–T6、rounds>5 防御、marking 漂移口径）：`/tmp/rvport-verify-e2e/notes.md`（会话级记录；若已清理，以 2026-12-06 技能侧设计 §5 为准）

要点索引（每项以上述文档为准）：

- D5 新任务类型 `AI_MIGRATION_VERIFY`（新 Handler/新表/DOMAINS 单射一条）：design §2 D5。
- D6 verify 输入 workspace 复用迁移 run 仓库 `runs/{migrationRunId}/`，容器 `/app/output` bind 宿主 `output/verify/` 子目录隔离：design §2 D6、§5.2 输出路径映射。
- D7 模型绑定复用迁移 run 的 resolveExecution 链，不新增 ModelProfileStage：design §2 D7。
- D8 产物通道复用 `StoredArtifactOwnerType.AI_MIGRATION` + 新 artifactType（VERIFY_RESULT/VERIFY_SCAN_RESULT/VERIFY_REPORT），verify run 主记录入新表 `ai_migration_verify_runs`：design §2 D8、§4。

delta spec 见本 change `specs/ai-migration-runtime/spec.md`（verification 运行时）与 `specs/backend-database-design/spec.md`（新表与 CHECK）。
