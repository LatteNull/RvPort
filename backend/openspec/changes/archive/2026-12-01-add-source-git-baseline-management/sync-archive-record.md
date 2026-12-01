# 规范同步与归档记录

日期：2026-12-01。工作目录为 `backend`，OpenSpec 根为 `backend/openspec`，保持 `dev`。本次只同步和归档文档，未修改实现、前端或工具源码，未操作远程环境，未提交或推送。

## 同步范围

共同步 14 个能力、49 项增量要求和 166 个增量场景，其中新增 20 项要求、修改 29 项要求。

- 新建 `source-git-baseline-management`、`source-repair-publication`、`source-baseline-analysis-chain` 三份主规范。
- 更新源码环境、源码分析输入、报告 AI 复核、报告运行时、任务运行时及主线推荐。
- 更新 AI 迁移运行时、运行 Git 历史、执行器、迁移报告闭环及人工修复流程。

合并保留未涉及的要求和场景，并协调本次语义涉及的旧表述：后续 Git 同步不得按 activate 自动推进基线；显式历史 revision 不得绕过基线门禁；报告保留四类扫描与第五类迁移来源的不同语义；运行只物化部分文件的旧规则由固定完整源码替代；运行 Git 和项目 Git 的回滚与发布分离；执行器技能沿用构建期获取、随镜像交付，同名容器清理必须核验归属。

## 校验与归档

- 归档前 planning artifacts 全部 done，任务 81/81 完成。
- 在后端根执行 `openspec validate add-source-git-baseline-management --strict`，通过。
- 执行 `openspec validate --specs --strict --json`，全部 53 份主规范通过。
- 逐项核对 49 个要求标题及 166 个增量场景，均在对应主规范中存在，未重复新增。
- 将 change 移至本目录，原有 23 个文件（含 `.openspec.yaml`）移动前后 SHA-256 完全一致；本记录为归档后新增。
- 归档后 `openspec list --json` 返回无活动 change。

本次为纯文档操作，没有重新运行单元测试或 Docker 验收。实现阶段的实际命令、覆盖率及构建限制见 [acceptance-results.md](acceptance-results.md)，历史过程见 [implementation-notes.md](implementation-notes.md)。OpenSpec 流程已结束。
