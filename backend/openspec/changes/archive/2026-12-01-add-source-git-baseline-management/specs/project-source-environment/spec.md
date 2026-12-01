## MODIFIED Requirements

### Requirement: 源码版本 API 必须支持修复后源码重新入库
后端 SHALL 提供源码版本列表、压缩包上传、Git 同步任务创建和显式最新基线确认 API，通过新增不可变 `source_revisions` 表记录表达不同提交的源码入库；首次导入建立基线，后续入库只更新候选 head，相同内容不创建空提交。

#### Scenario: 查询源码版本列表
- **WHEN** 已登录且有项目权限的用户调用 `GET /api/projects/{projectId}/sources`
- **THEN** 后端 SHALL 返回该项目的源码版本分页列表，并标记当前启用的分析基线及候选提交身份
- **AND** 响应 MUST NOT 返回 `archive_path`、`working_copy_path` 或私有仓库路径

#### Scenario: 上传源码压缩包
- **WHEN** 已授权用户调用 `POST /api/projects/{projectId}/sources/archive` 并上传合法源码压缩包
- **THEN** 后端 SHALL 将文件保存到 `RVPORT_UPLOAD_DIR` 管理的本地目录，创建对应 `source_imports` 记录，通过受管理 Git 初始化或候选提交发布生成 ARCHIVE revision
- **AND** 首次成功导入 SHALL 同时建立 initial、baseline 和 head；已有工作区的导入 SHALL 只更新 head
- **AND** 已有工作区请求 `activate=true` SHALL 返回 `SOURCE_BASELINE_CONFIRMATION_REQUIRED`，不创建导入副作用
- **AND** 响应 MUST NOT 返回服务器本地文件路径

#### Scenario: 修复后再次上传源码
- **WHEN** 同一项目已有基线并再次上传修复后的源码压缩包
- **THEN** 后端 SHALL 对不同文件树创建新提交与新 revision，登记新增、修改和删除，保持旧基线不变
- **AND** 后端 MUST NOT 覆盖旧源码版本记录；无变化 SHALL 返回 NO_CHANGES

#### Scenario: 创建 Git 同步任务
- **WHEN** 已授权用户调用 `POST /api/projects/{projectId}/sources/git-sync`
- **THEN** 后端 SHALL 校验 Git URL 不包含用户名、密码或 token，校验来源锁定及工作区并发资格
- **AND** 合法请求 SHALL 创建 `source_imports`、类型为 `SOURCE_GIT_SYNC` 的任务并投递队列，队列只包含任务 ID 等路由信息
- **AND** 任务输入快照 SHALL 固定 sourceImportId、脱敏 Git URL、可选 branch/commit/credentialId、首次初始化或候选导入语义及 expected head/version
- **AND** 已有工作区的 `activate=true` SHALL 在建任务前拒绝；输入 MUST NOT 包含明文凭据或带凭据的 URL

#### Scenario: Git 同步成功后产生源码版本
- **WHEN** `SOURCE_GIT_SYNC` 成功获取可接受的提交
- **THEN** 后端 SHALL 记录实际 checkout commit、对应 GIT revision 和内部工作副本引用，将 import 更新为 SUCCEEDED
- **AND** 首次导入 SHALL 建立基线，后续快进同步 SHALL 发布候选而不激活；相同提交复用 revision，非快进不得覆盖本地修复
- **AND** API MUST NOT 返回服务器本机工作副本路径

#### Scenario: 切换当前源码版本
- **WHEN** 已授权用户调用旧 `POST /api/projects/{projectId}/sources/{sourceRevisionId}/activate`
- **THEN** 后端 SHALL 验证项目及版本归属后返回明确的 `SOURCE_BASELINE_CONFIRMATION_REQUIRED` 和新确认接口指引
- **AND** MUST NOT 激活任意历史 revision 或绕过最新 head、工作区版本、幂等和后续模式校验
