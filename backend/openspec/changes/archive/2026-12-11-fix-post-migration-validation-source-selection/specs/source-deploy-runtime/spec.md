## MODIFIED Requirements

### Requirement: 源码部署任务必须绑定项目源码版本和环境
后端 SHALL 将源码部署作为构建验证任务内部准备能力，将指定项目的指定源码版本部署到项目当前运行环境配置中的源环境和目标环境。正式前端业务流程 MUST NOT 依赖单独的源码部署创建接口来启动构建。

新 BOTH 构建内部部署 SHALL 使用已冻结的可信修复验证身份，不要求候选已确认基线；复用必须属于同 buildRun/身份。公共独立部署与 SOURCE_ONLY 保留已确认版本边界，不能提交任意待确认 revision 绕过门禁。

#### Scenario: 构建任务执行时准备源码部署
- **WHEN** `BUILD_VALIDATION` worker 开始处理构建任务
- **AND** 当前源码版本在所需运行环境中缺少同环境配置版本及当前构建运行身份的成功源码部署记录
- **THEN** 后端 SHALL 校验任务中的源码版本属于任务项目
- **AND** 后端 SHALL 读取任务绑定的环境和环境配置版本
- **AND** 后端 SHALL 校验所需源环境或目标环境已配置且已启用
- **AND** 后端 SHALL 在当前构建任务内创建 `source_deploy_runs` 记录并执行源码传输
- **AND** 后端 SHALL 将成功部署记录 ID 回填到 `build_runs.source_deploy_run_id`
- **AND** 后端 SHALL 继续在部署目录执行构建脚本

#### Scenario: 创建双环境构建时准备源码部署
- **WHEN** 项目当前运行环境配置包含 x86 原始环境和 RISC-V 目标环境
- **AND** 用户创建默认双环境构建验证
- **THEN** 后端 SHALL 分别创建两个 `BUILD_VALIDATION` 任务和构建记录
- **AND** 每个构建任务执行时 SHALL 为自身环境创建或复用源码部署记录
- **AND** 两个部署记录 SHALL 绑定同一个 `sourceRevisionId`
- **AND** 两个部署记录 SHALL 保存同一个环境配置版本
- **AND** 两个部署记录 SHALL 拥有各自基于环境工作目录生成的 `remote_path`

#### Scenario: 创建 source-only 构建时准备源码部署
- **WHEN** 用户创建 `buildScope=SOURCE_ONLY` 的构建验证
- **THEN** 后端 SHALL 只创建项目当前 source/x86 环境的构建任务和构建记录
- **AND** 该构建任务执行时 SHALL 为 source/x86 环境创建或复用源码部署记录
- **AND** 后端 MUST NOT 为 target/RISC-V 环境创建源码部署记录

#### Scenario: 拒绝跨项目源码部署
- **WHEN** 构建创建或执行过程需要准备源码部署
- **AND** `sourceRevisionId` 不属于 URL 中的 `projectId` 或项目运行环境配置引用了非法环境
- **THEN** 后端 SHALL 拒绝请求
- **AND** 后端 MUST NOT 创建任务、源码部署记录或队列消息

#### Scenario: 拒绝不可用源码工作副本
- **WHEN** 构建执行过程需要准备源码部署
- **AND** 源码版本缺少可读的后端本机工作副本
- **THEN** 后端 SHALL 返回 `SOURCE_REVISION_WORKING_COPY_NOT_FOUND`
- **AND** 错误响应 MUST NOT 暴露服务器本机源码路径
- **AND** 后端 MUST NOT 投递队列消息

### Requirement: 源码部署路径必须由后端生成
后端 SHALL 使用环境工作目录生成远端源码部署路径，并 MUST NOT 接受客户端提交的任意远端部署路径。

新 BOTH 部署记录 SHALL 保存 buildRunId、sourceIdentity 和环境身份，构建重试只复用本运行目录；不得改写旧部署路径或暴露后端固定快照绝对路径。普通部署与 SOURCE_ONLY 的复用查询 SHALL 排除绑定验证构建的专用部署，即使源码 revision 和环境相同，也不能借用其隔离目录。

#### Scenario: 生成远端部署路径
- **WHEN** 后端创建源码部署记录
- **THEN** 新 BOTH 构建的 `remote_path` SHALL 使用 `<environment.working_directory>/rvport-validations/<sourceRevisionId>/<buildRunId>` 生成；SOURCE_ONLY 和非构建部署继续使用 `<environment.working_directory>/rvport-sources/<sourceRevisionId>`
- **AND** 后端 SHALL 将该路径保存到 `source_deploy_runs.remote_path`
- **AND** 任务输入快照 SHALL 保存部署记录 ID、项目 ID、源码版本 ID、环境 ID、force 和 timeout 配置；新 BOTH 内部部署额外保存固定 sourceIdentity、buildRunId 和环境配置版本，不传内部快照绝对路径

#### Scenario: 拒绝缺少工作目录的环境
- **WHEN** 用户创建源码部署任务
- **AND** 目标环境 `working_directory` 为空
- **THEN** 后端 SHALL 返回 `ENVIRONMENT_WORKING_DIRECTORY_REQUIRED`
- **AND** 后端 MUST NOT 创建部署任务或投递队列消息

#### Scenario: 不允许客户端指定远端路径
- **WHEN** 用户创建源码部署任务并提交 `remotePath` 或等效字段
- **THEN** 后端 SHALL 忽略该字段或返回参数校验错误
- **AND** 实际部署路径 MUST 继续使用后端生成路径

## ADDED Requirements

### Requirement: 修复验证部署必须隔离构建产物并校验固定内容
新 BOTH 构建 SHALL 绑定独立部署目录和验证身份；后端 SHALL 从固定 revision 快照校验并打包，不读取可变工作树或原始上传包。待确认修复部署只接受合法构建内部调用。

#### Scenario: 同一源码不同构建
- **WHEN** 同一 revision 先后创建两个 BOTH 构建
- **THEN** SHALL 使用不同 buildRun 隔离目录，不复用前一个运行的可变产物；各测试只能引用对应成功构建目录

#### Scenario: 重试原部署
- **WHEN** 同一构建 attempt 恢复并复用部署
- **THEN** SHALL 在副作用前检查项目、源码身份、buildRun、环境及 marker，未成功部署可受控重建，已成功终态不可重复覆盖产物

#### Scenario: 源码或 marker 不符
- **WHEN** 固定快照摘要、远端 marker 或实际目录归属不符
- **THEN** SHALL 明确失败或在原构建授权范围内安全重新部署，不能按路径存在或旧成功状态跳过验证

#### Scenario: 使用中目录
- **WHEN** 关联测试持有有效产物使用租约
- **THEN** SHALL 拒绝清理或重写该构建目录，租约恢复遵守 attempt fencing，不误删用户其他路径
