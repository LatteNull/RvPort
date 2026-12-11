# 修复源码验证联调夹具

`cases.json` 是不含凭据的静态请求/场景表。所有名称 A/B/C、BUILD 和 TEST UUID 都是占位标识，不能作为成功验收记录。

1. 在专用本地 Compose 中创建项目，上传仅包含 main.c 的压缩包。初始代码为 `#include <stdio.h>` 与 `int main(void) { puts("BEFORE"); return 0; }`，初始化基线 A。
2. 配置专用 SSH 源/目标环境；先对 A 进行双端构建，再通过正常人工修复会话将 BEFORE 改为 AFTER，得到 B。AI 路径须通过正常 AI 发布协议生成 B，不能仅修改数据库中的 HEAD 模拟发布成功。
3. 保持 B 未确认，按 currentBuild 请求创建双端验证；检查真实输出、commit/tree、sourceIdentity、buildBatchId、每侧部署目录及 marker。SOURCE_ONLY 和显式 HISTORY A 应输出 BEFORE。
4. 使用同一 testBatch UUID 分别绑定 B 的两侧成功构建，测试不传目录，应在对应构建根执行并输出 AFTER。再测子目录、同根绝对路径、逃逸路径、符号链接和报告回收。
5. 确认 B，验证其 sourceIdentity 不变且已有结果仍有效；再次发布 C，确认 B 仅剩历史事实。覆盖无变化、失败、取消、恢复、重复投递及跨批次/跨项目拒绝。
6. SSE 后重读 overview、readiness、latest；历史源码、报告和修复 diff 仍可查询，分析基线不被构建自动更新。

具体字段及旧前端覆盖风险见 [对接文档](../../../../docs/修复源码构建验证对接.md)。验收须记录实际请求、响应、测试输出、资源前缀和清理清单。异构硬件未实际运行时应明确说明，不将本地同架构双端夹具表述为真实 RISC-V 性能验证。
