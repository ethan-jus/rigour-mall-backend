# 商城共享开发环境发布手册

日常步骤见 [协同开发规范](../CONTRIBUTING.md)。两个仓库共用开发主机上的发布程序，更新该程序需要维护者核对差异后单独安装。GitHub 无权更新主机脚本、Compose 模板和 SSH 授权文件。此流程只适用于开发环境。

## 一次性配置与轮换

1. 两仓各建 `development` 环境，仅允许分支 `develop`。分别设置 `DEV_HOST`、`DEV_HOST_KEY`（经独立渠道核对的 SSH 主机公钥，算法和公钥两列）和 `DEV_SSH_KEY`（各自专用私钥）。私钥直接通过标准输入交给 `gh secret set --env development`。轮换时验证新钥后撤销旧公钥。
2. 在开发机将审核后的 [mall-dev-release](mall-dev-release) 安装至 `/usr/local/sbin/mall-dev-release`，root 持有，权限 0755。为前端、后端分别使用独立无密码登录凭据的系统用户 `mall-cd-web`、`mall-cd-api`，仅允许受限公钥认证。用户没有 Docker 组权限。主目录及授权文件归 root，公钥以 `restrict,command="sudo -n /usr/local/sbin/mall-dev-release web"` 或对应的 `api` 命令开头。sudoers 只允许该用户无密码执行本组件的精确命令，安装前用 `visudo -cf` 校验。
3. 使用现有 `current` 软链及相邻的 `releases`、`config`、`backups`、`logs` 目录。`release.env` 记录两个镜像，`revision.txt` 每行记录 backend 或 web 与提交号。运行时与迁移凭据分别保存在服务器 `dev.env` 和 `migrate.env`，权限 0600。确认现有 MySQL 客户端镜像、办公网覆盖文件及 Docker 网络与程序匹配。备份和发布目录限制为 root 可读。
4. 运行 `python3 deploy/test_release.py`。部署任务只传入提交号、镜像摘要和作业期只读令牌，主机核对 develop 最新提交和镜像标签，使用临时 Docker 配置拉取，再清除登录信息。不要将个人 GitHub 令牌、服务器管理密钥或数据库凭据放入工作流。

## 自动迁移的前提

仅接入已经完成 [首页 Banner 分阶段升级](../docs/architecture/首页Banner.md#上线前检查与回退) 的共享开发环境。新旧节点均须具备字典分组鉴权。每次后端发布先核对 Flyway 中 V202612161101、V202612161102 的脚本及成功标记。未完成、执行失败或记录不符会阻断自动发布。先按专项手册隔离旧接口并完成分阶段升级，禁止通过自动重试跨越权限边界。

## 发布异常

- 先查对应提交的 Actions。失败时核对主机 `current/revision.txt`、容器实际镜像、健康状态与 `logs/cd-组件-提交号.log`（外部命令失败时生成）。日志可能含内部信息，请勿直接粘贴到公开仓库。
- 过期任务被拒绝时检查最新提交。连接中断时先核对运行状态，确认是否已切换。手工维护也必须持有 `.onsale-deploy.lock`，禁止并发重启。
- 更换镜像前校验开发库备份并执行迁移。若迁移失败，检查 Flyway 历史与实际表结构，按兼容方式修复后重试。禁止自动恢复旧库覆盖新增业务记录。
- 健康检查失败时程序用旧版 Compose 和镜像恢复本组件。若回退也失败，保留日志，核对 current 和实际容器，按上个健康版本的 `release.env` 恢复受影响服务后再次验证。若新版本已通过探针但验收发现业务问题，通过回退 PR 修正代码，保留已执行的迁移文件。
- 定期核对磁盘容量、GHCR 镜像和备份保留范围。清理前确认当前版本及上次健康版本都可用，禁止全局清理共享 Docker 主机。
