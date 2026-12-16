# 瑞盖体育商城后端统一开发规范

本目录为 `rigour-mall-backend` 的正式开发、接口契约与数据库设计规范，适用于全体后端、管理 Web 与小程序联调成员。协作流程与分支保护见 [CONTRIBUTING.md](../../CONTRIBUTING.md)，AI 辅助开发约定见 [AGENTS.md](../../AGENTS.md)。

## 规范目录

| 文档 | 覆盖范围 |
|---|---|
| [HTTP API 与权限契约规范](api.md) | URL 前缀、JSON 登录与 Redis Bearer Token、多端安全链、分页、RFC 9457 错误体、乐观锁与幂等、权限与数据范围、OpenAPI 维护 |
| [数据库与库表设计规范](database.md) | 表命名与模块前缀、全库统一 `BIGINT` 主键、UTC 时间与金额、公共列、禁跨模块物理 FK、删除策略、索引、导出与 Flyway 迁移 |
| [管理端导入导出接入指南](import-export.md) | 字段定义、主档继承与复用、权限、事务和回归示例 |
| [Java 与 MyBatis 开发规范](java.md) | 模块边界、`mall-application` 分包、代码风格、MyBatis XML 与 `BaseMapper` 边界、事务与导出红线、外部 SDK 接入规范、测试要求 |
| [多人与 AI 协同、版本管理、测试与发版规范](collaboration.md) | 防重复建表与接口、Flyway 防撞车、跨模块契约先行、AI 开发守则、Git/Commit/PR 合并、测试分级、滚动发版与回滚 |

## 一页速查红线（最终裁决）

无论历史原型、旧 Word 接口文档还是早期存量代码如何写法，**全组开发一律以本目录规范为唯一准绳**：

| 契约项 | 统一标准（以此为准） | 明确废弃的旧写法 |
|---|---|---|
| **URL 前缀** | 管理端 `/api/admin/v1`、小程序 `/api/mini/v1`、第三方回调 `/api/callback/v1`、内部任务 `/api/internal/v1` | ~~`/api/v1/admin`、`/api/v1/shop`~~ |
| **认证与会话** | 管理端与小程序端统一采用 **JSON 登录 + Redis 托管的不透明 Bearer Token**（支持即时踢人/改权生效、多实例共享），三端独立 `SecurityFilterChain` | ~~管理端 `formLogin` + MySQL `SPRING_SESSION` + CSRF~~ |
| **成功响应** | **裸 DTO + 标准 HTTP 状态码**（200/201/204），空集合返回 `[]` | ~~统一外层包壳 `{code, message, data}`~~ |
| **错误响应** | **RFC 9457 `ProblemDetail`**（`application/problem+json`），全局统一含稳定 `code` 与字段级 `errors`；校验失败 `400` | ~~自定义错误壳 / HTTP 422 / 401/403 空响应体~~ |
| **分页契约** | 请求 `page`（≥1）、`size`（1~100）；响应 `{items, total, page, size}` | ~~`pageSize` / `records` / `list`~~ |
| **权限模型** | 沿用并升级 `mall-identity`：6 内置角色 + 自定义角色 + 动态菜单 + 按钮权限 + 数据范围；权限快照走 Redis 缓存并按版本失效 | ~~静态固定角色 / 每次请求实时扫库拼权限~~ |
| **主键与 ID** | **全库一刀切统一 `BIGINT UNSIGNED`**（含重整后的 `iam_*`、`support_*`），JSON 传输统一序列化为 **`String`** | ~~`CHAR(36)` 与 `BIGINT` 混合主键 / JS Number 传长整型 ID~~ |
| **表间外键** | 模块内按需建约束；**严禁跨业务模块建物理外键**，改为逻辑引用 + 应用层校验 | ~~跨模块建物理 FK~~ |
| **SQL 写法** | 单表按主键简单 CRUD 可用 `BaseMapper`；分页、动态筛选、数据权限、联表、乐观锁**强制 Mapper XML**；禁止 `Wrapper` / SQL 注解 / JPA 混用 | ~~注解拼接 `<script>` SQL / 滥用 `QueryWrapper` / JPA 实体~~ |
| **事务与导出** | 严禁在导出流式写出或外部 HTTP 调用外层挂 `@Transactional` | ~~导出方法整体标 `@Transactional` 占死连接池~~ |
| **外部集成** | 优先 JDK `HttpClient` 轻封装或官方兼容轻客户端；禁止随意引入绑定旧版 Boot/Jackson 的第三方 Starter | ~~直接引入不兼容 Boot 4 / Java 25 的老旧 SDK Starter~~ |
| **多人与 AI 协同** | 模块单写 + 跨模块契约先行（先合 `api` PR 再并行）+ Flyway 防撞车 + AI 严禁越界改动/虚报验证 | ~~各自建冗余表 / 都写 `V8__*.sql` / 巨型 AI PR 直接混改他人代码~~ |
| **版本与发版** | `main`（生产稳定）+ `develop`（日常联调）+ 个人短期分支 + Conventional Commits + Squash 合并 + 生产迁移与启动分离 + 不可变镜像滚动发布 | ~~直接 push `main`/`develop` / 脏工作区混提交 / 应用启动自动跑生产迁移 / 破坏性单步删改列~~ |
| **接口文档** | **OpenAPI（`springdoc-openapi`）为唯一事实源**，随代码评审同步更新 | ~~人工维护 Word 接口文档~~ |

## 提交 PR 前自查

1. **边界检查**：无业务模块间直接 Maven 依赖，无跨模块访问 `internal` 包，无跨模块物理 FK，`mall-application` 按业务域分包。
2. **安全检查**：管理端/小程序端走对应 `SecurityFilterChain`，列表、详情、统计、导出、写入执行一致的权限与数据范围过滤。
3. **契约检查**：JSON 入参带 `@Valid`、分页/错误码/`ProblemDetail`、ID 字符串序列化、时间（RFC 3339）与 OpenAPI 注解完整对齐。
4. **验证检查**：本地通过 `python3 scripts/repository_policy.py` 与 `./mvnw -B -ntp verify`（仅报告实际运行的验证项）。
