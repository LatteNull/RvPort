# ai-migration-executor-runtime Specification

## Purpose

TBD - created by archiving change add-ai-migration-executor. Update Purpose after archive.

## Requirements

### Requirement: 执行器镜像必须自带构建期自检

执行器镜像（pi + qemu-user-static + RISC-V 交叉工具链 + provider extension + 入口脚本）SHALL 在构建期自检 `pi --version`、`qemu-riscv64 --version` 与交叉编译器版本，任一失败 SHALL 中断构建；构建入口与出口 SHALL 模板化以支持受限网络。

#### Scenario: 构建自检失败
- **WHEN** 镜像构建期内任一自检命令不可用
- **THEN** 构建 SHALL 失败，不得产出镜像

#### Scenario: 受限网络构建
- **WHEN** 提供内网 apt/node/npm 构建参数
- **THEN** 构建 SHALL 使用给定源完成，不依赖公网默认源

### Requirement: 迁移执行必须在一次性容器中运行且可取消

后端 SHALL 以 `docker run --rm` 启动命名容器执行迁移（workspace 挂载、模型凭据经显式环境变量注入、代理环境置空）；任务取消或超时 SHALL 终止容器；启动前 SHALL 在核对任务归属标签及 attempt 身份后清理本次任务的残留容器，不得仅凭同名删除其他实例。

#### Scenario: 正常执行
- **WHEN** 迁移任务在容器模式执行
- **THEN** 容器 SHALL 以任务唯一命名启动，退出后自动清理，退出码映射任务结果

#### Scenario: 取消与超时
- **WHEN** 任务被取消或超出执行预算
- **THEN** 对应容器 SHALL 被终止，任务按取消/超时语义落终态

#### Scenario: 同名残留
- **WHEN** 启动时存在同名容器（重试场景）
- **THEN** 后端 SHALL 先校验容器的项目、任务和 attempt 归属；仅清理本次任务可回收的残留容器后启动新实例，归属不符或旧 attempt 无权清理时拒绝

### Requirement: 技能必须内置于执行器镜像

迁移技能（`riscv-migrate`）SHALL 在执行器镜像构建时获取并装入镜像技能目录，随镜像交付；独立验收 SHALL 显式指定已核验的完整 `SKILLS_REVISION` SHA 并记录镜像身份。容器启动时 MUST NOT 挂载任何技能卷，后端运行时 MUST NOT 访问技能远端仓库。技能更新 SHALL 经镜像重新构建与发布完成，不新增运行期技能更新能力；本能力不要求将技能源码迁入后端仓库。

> 修订记录（2026-11-24）：本要求原为「技能必须以 git 管理的卷装载并支持受控更新」，后来改为随镜像发布。本次基线管理同步保留镜像交付与运行期禁用远端更新，协调为现有构建期获取技能的实现边界。

#### Scenario: 离线启动
- **WHEN** 部署环境无法访问技能远端仓库
- **THEN** 迁移执行 SHALL 不受影响，镜像内技能直接可用

#### Scenario: 技能可写
- **WHEN** 技能脚本需要在自身目录下写入运行期文件
- **THEN** 该写入 SHALL 成功（镜像内技能目录不设只读）

#### Scenario: 技能更新
- **WHEN** 需要调整技能内容
- **THEN** SHALL 更新构建使用的技能版本并重建执行器镜像，记录实际技能提交与镜像身份；重建后的容器 SHALL 使用镜像内新技能，不在运行时拉取更新

#### Scenario: 无技能管理接口
- **WHEN** 任何用户访问原技能查询或更新接口
- **THEN** 后端 SHALL 返回未找到，不得提供运行期更新能力

### Requirement: 执行通道必须可配置回退

迁移执行通道 SHALL 支持容器模式与子进程模式配置切换；两模式 SHALL 产出同一套产物合同；切换 MUST NOT 要求数据迁移。

#### Scenario: 回退到子进程
- **WHEN** 配置切换为子进程模式
- **THEN** 迁移任务 SHALL 按既有子进程路径执行，产物与校验行为不变

#### Scenario: 容器执行失败回退验证
- **WHEN** 容器模式执行失败
- **THEN** 运维 SHALL 能切换子进程模式恢复迁移能力，无需代码回滚

### Requirement: 执行器必须隔离项目仓库与运行工作区
一次性执行器 SHALL 仅访问授权运行的固定输入、source、baseline 和输出目录，MUST NOT 获得项目仓库、其他运行、宿主 Docker socket 或其他用户凭据。Worker SHALL 控制目录映射、镜像、资源、网络、命名及清理范围，运行结束校验输入并通过发布适配器提交源码，执行器不得直接修改项目 refs。技能继续随镜像交付，不新增技能卷或远端更新。

#### Scenario: 本地真实执行器验收
- **WHEN** 独立 Compose 启动后执行迁移
- **THEN** SHALL 使用本次构建的 backend/executor 镜像、专用宿主 bind 目录及本地模型夹具，核对实际 mounts/网络/资源/标签并验证发布结果
- **AND** 默认 Compose 构建或进程适配器测试不得代替动态容器验收

#### Scenario: 隔离攻击与恢复
- **WHEN** 执行器试图越界读取/写入，或旧 attempt 重试清理容器
- **THEN** 越界访问 SHALL 被拒绝，清理只命中本验收/任务所属容器，不影响其他实例；取消/重启保留运行历史但释放或围栏旧写租约

#### Scenario: 模式一致
- **WHEN** 使用已有子进程模式或容器模式
- **THEN** SHALL 执行同一冻结源码、结果验证及项目发布合同；两种模式各有单元测试，最终验收包含实际容器路径
