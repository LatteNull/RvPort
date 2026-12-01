## ADDED Requirements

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
