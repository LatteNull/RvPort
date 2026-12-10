## Why

当前扫描依据源端 AST/BC 与两端 profile 判断风险，仍可能将 x86 分支中的 intrinsic 作为浮点问题，且缺少对 RISC-V 实际选中实现的比较。迁移精度分析需要围绕同一计算的双端数值语义建立证据，并将“结果可能不同”和“目标精度下降”分别判断。

## What Changes

- 新增显式双端比较模式，分别绑定源码修订、编译配置、实现选择、AST/IR、运行库及环境能力，支持通用实现与架构分别实现。
- 建立带依据的计算配对，覆盖统一接口下的跨文件、宏分支及运行时分派。实现选择、配对或环境证据缺失时保留局部 unknown 和覆盖分母。
- 将纯 intrinsic 可移植性、架构类型和缺失目标实现交由 KBscanner 的职责契约处理。浮点比较可使用 intrinsic 数值语义作为证据。
- **BREAKING** 新比较模式的默认规则语义改为计算对的迁移数值差异，排除 `architecture-specific-fp-api` 可移植性告警。旧请求按固定版本保留既有默认集合和单端行为，结果明确分析模式。
- 保留独立候选、置信度隔离、抑制和预算，增加配对、目标位置和选择依据，使用 v2 受约束扩展表达双端审计。
- 区分已证明语义差异、可能数值偏差、精度下降及证据不足。精度下降需要参考结果/误差界、输入域和误差准则，采样验证限定于实际样本。
- 补充后端输入编排影响与跨根交接合同、真实双端语料、独立 oracle、性能和整体及受影响模块双覆盖率门禁。

## Capabilities

### New Capabilities

- `cross-architecture-numerical-comparison`：双端实现选择、计算配对、数值语义比较、精度判定及 KBscanner 职责交接。

### Modified Capabilities

- `compilation-context-ingestion`：按版本与端角色摄取编译配置，记录缺失端和选择完整性。
- `floating-point-risk-detection`：按分析模式锁定规则集合，九类数值风险按计算对评估，隔离架构兼容性职责。
- `scanner-runtime-foundation`：按模式驱动规则、双端分母、配对预算和失败隔离。
- `scanner-io-contract`：新增双端请求、结果 v2 比较扩展、兼容迁移及精度证据契约。
- `shared-bitcode-artifact-consumption`：独立验证两端不可变 BC 与角色，阻止跨端证据误用。
- `scanner-analysis-cache`：双端选择、配对和比较语义进入依赖指纹，精度策略与结果每次重新评估。
- `scanner-quality-gates`：按模式审计原十规则去向，增加双端真实语料、误差参考和全范围覆盖率验收。

## Impact

实施范围为本工具的 protocol/schema、compilation、facts、AST/IR evidence、profiles/build contexts、候选/配对、rules、projection、缓存、CLI、测试与文档。旧结果保持历史语义，部署后新请求才能生成双端比较结果。

后端当前 `prepare_specialized_analysis.py` 构造 schema 1.4 的单份编译输入并引用源端 BC。产品接入需要独立后端 change 覆盖双端制品就绪、能力协商、请求构造、结果存储/消费和重试。当前提案包含详细交接与工具侧合同夹具，后端和 KBscanner 的实现授权按各自 OpenSpec 根处理。不得将工具 CLI 验收等同于产品双端流程已经上线。

工作区现有 KBscanner 分支选择工作可提供未来证据契约，实施时须按其已发布版本和摘要核验。编译与验证均在 Docker 中完成，所有新增/修改/复用模块同步单元测试，整体及受影响 Python/C++ 模块行与分支覆盖率均至少 90%。
