# Codex CHAT 推理回传与失败诊断

适用固定 Codex 0.165.0、OpenCodex 2.94.0 的受管 CHAT 路径。原生 Responses、DSH、OpenCode 沿用各自 Adapter。本次无新增 HTTP endpoint、数据库迁移或前端修改，也没有升级第三方依赖。

## 原因与行为

Codex 在工具执行后会携带 reasoning item 请求下一轮。OpenCodex 用 `ocxr1:` 编码 JSON 保存已收到的推理文本；旧准入层一律拒绝 encrypted_content，导致工具已执行但下一轮失败。原始历史任务缺少具体 stderr 原因，不能把本次复现反填为其全部 attempt 的确定根因。

现在只允许严格校验的 txt envelope。校验包括字段/类型、base64、UTF-8、重复 JSON 键、2 MiB 请求/编码上限、1.5 MiB 解码上限、8 层嵌套和 256 个 reasoning item。空文本合法；原生不透明密文、未知版本/字段和错误工具关联继续拒绝。通过校验后原始请求字节交给 OpenCodex，自有代码不转换协议、不删推理字段。该编码前缀不具有签名或身份认证含义。

第三方配置只为当前模型保留 reasoning_content，并禁止自动生成推理占位文本。固定 Codex 回传的 `content:null` 合法；尚未验证的纯文本 reasoning 和 sig/red/upd/krc/nat 不开放。

## 对接与运维

任务详情、追加日志和报告失败摘要沿用既有诊断结构 `report-ai-execution-diagnostic.v1`。可信准入拒绝返回：

- errorCode：`REPORT_AI_BRIDGE_REQUEST_INVALID`。
- category / component / phase：`INVALID_REQUEST` / `BRIDGE_ADMISSION` / `REQUEST_ADMISSION`。
- reasonCode：白名单原因，例如 `REASONING_ENVELOPE_INVALID`、`REASONING_LIMIT`、`BODY_LIMIT`。
- retryable：false；保留实际退出码、attempt、失败批次、计时、采集字节数、清理和累计预算。
- message / messageEn：固定中英文说明；不含推理正文、提示词、源码、URL、凭据或原始 stderr。

事实通过 supervisor 私有状态 FD 到受管监管层，FD 不传给 Codex、OpenCodex 或工具。stdout/stderr、模型文本或工具回显不能冒充控制事实。坏格式、未知版本、超限、截断或缺失记录降为 UNKNOWN，按已有预算规则处理；明确拒绝不自动重试。真正的 timedOut 和次要清理失败仍保留，不能覆盖已知主因。

报告仍要求所有预期唯一输入及证据完整验证后才能发布。失败批次不写成功检查点，不把未执行条目标为“证据不足”；已验证批次保留以供合法恢复。历史成功报告、人工决定、确认清单与普通报告不受影响。历史失败记录不补写、不复活。

## 验证入口

工作目录为仓库根。使用独立名称和网络，不能复用用户当前部署数据。

```powershell
docker build --target unit-test -t rvport-codex-reasoning-unit:local -f backend/Dockerfile .
docker run --name rvport-codex-reasoning-unit-check --memory=6g --cpus=2 -e MAVEN_OPTS=-Xmx1536m rvport-codex-reasoning-unit:local
```

入口执行 Maven clean verify，JaCoCo 同时检查整体与全部包。Python 另按 `src/test/fixtures/README.md` 运行分支覆盖率；本次模型夹具 report_ai_diagnostics_model、source_baseline_model 也须纳入统计。实际执行、完整 Compose 和真实模型证据以本 change 的验收记录为准，不能以本说明替代通过记录。
