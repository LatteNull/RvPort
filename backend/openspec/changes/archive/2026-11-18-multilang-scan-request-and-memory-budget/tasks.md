# Tasks: multilang-scan-request-and-memory-budget

## 1. 多语言与源架构透传

- [x] 1.1 `KbScanRequest`/`KbScanInput` 增加多语言提交与 `sourceArch` 字段；便捷构造器保持单语言旧调用兼容（`KbScanInput.java:12-27`）。
- [x] 1.2 运行时命令拼装追加 `--source-arch`，别名归一化、缺省 `x86`（`KbScanRuntimeService.java:319-320,847`）。
- [x] 1.3 单测：`KbScanServiceTests`/`KbScanRuntimeServiceTests` 覆盖多语言、别名归一化、默认行为不变。

## 2. 扫描子进程内存闸门

- [x] 2.1 `RvPortProperties.KbScan.memoryLimitMib`（缺省 2048，0 关闭）；`KbScanRuntimeService` 注入 `KB_SCANNER_MEMORY_LIMIT_MIB`（`KbScanRuntimeService.java:288,855-856`）。
- [x] 2.2 docker-compose worker 配置 `mem_limit`（`docker-compose.yml:230`）并注明配合内存限额环境变量。
- [x] 2.3 扫描器侧 RLIMIT_AS 与 `pipeline.memory-budget-exceeded` FATAL 诊断（`tools/kb-scanner/kb_scanner/cli.py`、`pipeline/orchestrator.py`，单测 `tests/unit/test_memory_guards.py`）。

## 3. 构建验证重试复用部署记录

- [x] 3.1 `SourceDeployExecutor.ensureDeployed` 非 force 重试按 `task_id` 查回既有（含 FAILED）记录复用重部署（`SourceDeployExecutor.java:90-93`）；`SourceDeployRepository.findByTaskId`（`:71`）。
- [x] 3.2 单测：`SourceDeployExecutorTests` 覆盖失败重试复用、成功记录直接复用、force 不受影响。

## 4. 测试容器可复现

- [x] 4.1 surefire 显式 `-Xmx512m`（`pom.xml:192`）。

## 5. 验收

- [x] 5.1 全部改动随 PR #22 验证（JDK25 容器 KbScan* 87/87）；2026-11-30 在当前树复跑 `cn.rvport.backend.kb.**` + `cn.rvport.backend.source.**`：259 条，0 失败，1 条条件 DB 测试跳过，BUILD SUCCESS。
- [x] 5.2 `openspec validate 2026-11-18-multilang-scan-request-and-memory-budget --strict` 通过（经 npx @fission-ai/openspec 执行）。
