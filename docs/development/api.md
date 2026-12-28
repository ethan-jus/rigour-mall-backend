# HTTP API 与权限契约规范

本规范适用于管理后台（Web）、微信小程序及外部渠道回调的全部 HTTP 接口。接口路径、参数、状态码与示例以 `springdoc-openapi` 生成的 OpenAPI 契约为唯一事实源，**不再使用离线 Word 文档作为开发依据**。

## 1. 路径与版本前缀

| 端 / 场景 | 统一前缀 | 说明 |
|---|---|---|
| 管理后台 Web | `/api/admin/v1` | 员工登录、系统管理及全部后台业务接口 |
| 微信小程序 | `/api/mini/v1` | C 端/俱乐部客户接口与公开只读接口（如已发布 FAQ） |
| 第三方回调 | `/api/callback/v1` | 支付、退款、电子签约、物流等外部回调，须独立验签与持久化去重 |
| 内部调度/任务 | `/api/internal/v1` | 仅限内网或受控调度凭证访问，禁止暴露至公网网关 |

### 1.1 RESTful 风格约定

- 资源名使用复数 `kebab-case`（如 `/api/admin/v1/stock-plans`、`/api/admin/v1/support/tickets`）。
- 路径参数定位资源（`/{id}`），查询参数表达筛选、排序与分页，JSON 请求体表达写入载荷。
- 动作类状态流转使用语义化子资源或动名词（如 `PUT /{id}/visibility`、`POST /{id}/cancellations`、`POST /{id}/reviews`），禁止在路径中堆砌动词（如 ~~`/deleteOrder`~~）。
- 上传接口使用 `multipart/form-data`；导出接口返回 `text/csv; charset=UTF-8` 或声明的 Excel MIME 类型，并附带 `Content-Disposition`。

## 2. 认证、多端安全链与权限契约

### 2.1 多端独立安全链（`SecurityFilterChain`）

`mall-application` 必须按路径前缀拆分独立的 `@Order` `SecurityFilterChain`，**禁止共用一条全局安全链**：

1. **管理端链（`/api/admin/v1/**`）**：无状态（`STATELESS`）、关闭 CSRF、校验管理端 Redis Bearer Token、装载员工权限与数据范围上下文。
2. **小程序端链（`/api/mini/v1/**`）**：无状态（`STATELESS`）、关闭 CSRF、公开白名单放行（如已发布 FAQ/首页公开内容/微信登录），其余接口校验小程序端 Redis Bearer Token。
3. **第三方回调链（`/api/callback/v1/**`）**：无状态、关闭 CSRF、关闭登录鉴权，由各渠道过滤器/控制器执行独立签名验签与幂等去重。
4. **健康检查与文档链**：`/actuator/health/**` 放行探活；`/v3/api-docs/**` 与 `/swagger-ui/**` 在非生产环境按需开放或受权限保护。

### 2.2 统一 JSON 登录 + Redis Bearer Token

管理后台与小程序端统一采用 **JSON 登录 + Redis 托管的随机不透明 Bearer Token**（而非无法主动吊销的无状态 JWT）：

- **请求头**：`Authorization: Bearer <token>`（服务端严格区分管理端与小程序端 Redis Key 命名空间，防止跨端混用）。
- **管理端登录**：`POST /api/admin/v1/auth/login`，支持 `application/json` 请求体（统一可扩展 `PASSWORD` 账号密码模式与 `SMS` 手机验证码模式），登录成功返回 `200 OK` 及 `{accessToken, tokenType: "Bearer", expiresIn, user}`。
- **实时失效与踢人**：
  - Token 关联的会话与员工权限快照缓存于 Redis，并绑定 `credentialVersion`（账号凭据版本）与角色权限版本；
  - 停用账号、重置/修改密码、退出登录时立即删除对应 Redis Token 并递增 `credentialVersion`，多实例下次请求即时失效；
  - 修改角色权限时刷新权限缓存版本，员工无需重登即可按最新权限生效，避免每次请求扫 MySQL 拼装权限。
- **防爆破**：登录失败计数与锁定状态统一使用清晰、并发安全的计数策略，避免 SQL 同句赋值边界错误。

### 2.3 管理端权限与数据范围模型

沿用并完善 `mall-identity` 的细粒度授权模型（6 类内置角色 + 自定义角色 + 动态菜单 + 按钮权限 + 数据范围）：

- 菜单树、路由 `path` 与组件 `viewKey` 由 `GET /api/admin/v1/auth/me` 下发。
- 控制器通过 `@PreAuthorize` 校验操作权限；服务与 Mapper XML 强制按数据范围（`SELF` 仅本人 / `UNIT` 所属部门或仓库 / `ALL` 全部数据）过滤。
- 同一模块的列表、详情、统计、导出与写入必须执行一致的数据范围校验；导出权限可独立于列表权限收紧。
- **越权返回码**：未认证或 Token 失效返回 `401`；缺少操作权限返回 `403`；超出数据范围的目标详情统一返回 `404`（避免暴露资源存在性）。

### 2.4 小程序端数据归属

- 客户接口一律按当前 Token 绑定的 `userId` 与服务端核验通过的俱乐部采购身份过滤；**禁止信任客户端直传的 `userId` 或未核验的 `clubId`**。

## 3. 请求体、数据类型与字段约定

- JSON 字段统一使用 `lowerCamelCase`。
- 每个写接口使用独立请求 DTO，禁止将数据库实体直接暴露为 Controller 入参或出参。
- 所有写接口入参**必须标注 `@Valid`** 并使用 Jakarta Validation（`@NotBlank`、`@NotNull`、`@Size`、`@Min`/`@Max` 等）完成入口校验。
- **ID 类型**：全库统一 `BIGINT UNSIGNED` 主键，在 JSON 请求与响应中**一律序列化为 `String`**（避免 JavaScript 超过 $2^{53}-1$ 丢精度）。
- **日期与时间**：
  - 纯日期：`YYYY-MM-DD`；
  - 时间点：带时区偏移的 RFC 3339 字符串（如 `2026-12-12T17:00:00+08:00` 或 `2026-12-12T09:00:00Z`），服务端入库统一转为 UTC。
- **金额**：后端使用 `BigDecimal`，OpenAPI 明确币种（CNY）、单位与精度（默认 2 位小数）；禁止 `double`/`float`。
- **更新语义**：`PUT` 表示完整替换，`PATCH` 表示局部状态/字段更新；接口文档明确省略字段、显式传 `null` 和空数组 `[]` 的语义。

## 4. 成功响应规范

- **不套外层 `{code, message, data}` 壳**，直接返回业务 DTO，以标准 HTTP 状态码表达结果：
  - `200 OK`：查询成功，或需要返回结果的写操作；
  - `201 Created`：创建资源成功，返回新资源 DTO（或含 `id` 的创建结果）；
  - `204 No Content`：删除、状态切换、退出登录等成功且无需响应体的操作。
- 集合字段为空时返回 `[]`，禁止返回 `null`。

## 5. 分页规范

- 统一查询参数：
  - `page`：页码，默认 `1`，最小为 `1`；
  - `size`：每页条数，默认 `20`，范围 `1` 到 `100`；超出范围返回 `400`（`VALIDATION_FAILED`）。
- 统一响应结构（定义在 `mall-foundation` 共享分页 DTO）：

```json
{
  "items": [],
  "total": 35,
  "page": 3,
  "size": 20
}
```

- 列表查询与 `total` 计数必须复用同一过滤条件与数据权限范围；分页排序必须确定，末位追加唯一主键（如 `ORDER BY created_at DESC, id DESC`）。

## 6. 统一错误响应（RFC 9457 `ProblemDetail`）

- 由 `mall-application` 的**全局 `@RestControllerAdvice`**（覆盖全部 Controller，禁止仅绑定个别控制器）以及 Spring Security 的 `AuthenticationEntryPoint` / `AccessDeniedHandler` 统一输出 `application/problem+json`，**严禁返回空响应体**。
- 错误体必须包含 `status`、`title`、`detail` 和稳定机器可读 `code`（`UPPER_SNAKE_CASE`）；参数校验失败额外包含 `errors` 数组（每项含 `field`、`code`、`message`）。
- `500` 错误仅返回通用提示，异常堆栈与敏感信息只记录在服务端日志。

| HTTP 状态码 | 语义 | 标准 `code` 示例 |
|---|---|---|
| `400` | 参数缺失、格式错误、枚举非法、校验不通过 | `VALIDATION_FAILED`、`INVALID_PARAMETER` |
| `401` | 未认证、Token 缺失或已失效/被踢下线 | `UNAUTHENTICATED`、`TOKEN_EXPIRED` |
| `403` | 缺少操作权限 | `FORBIDDEN` |
| `404` | 资源不存在或不在当前用户数据范围内 | `NOT_FOUND` |
| `409` | 乐观锁版本冲突、唯一键冲突或业务状态不允许 | `VERSION_CONFLICT`、`DUPLICATE_RESOURCE`、`STATE_CONFLICT` |
| `429` | 触发频控/限流（如短信验证码、登录爆破锁定） | `RATE_LIMITED`、`ACCOUNT_LOCKED` |
| `500` | 未预期服务端异常 | `INTERNAL_ERROR` |

### 6.1 字段校验错误示例（HTTP 400）

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "请求参数校验未通过",
  "code": "VALIDATION_FAILED",
  "errors": [
    {
      "field": "size",
      "code": "MAX",
      "message": "每页条数不能超过 100"
    }
  ]
}
```

### 6.2 乐观锁版本冲突示例（HTTP 409）

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "数据已被其他用户更新，请刷新后重试",
  "code": "VERSION_CONFLICT"
}
```

### 6.3 在售商品、订单和财务的异常联调

后台和小程序的在售、促销、订单、账期、合同和财务接口沿用上面的错误结构。对经过业务服务的失败请求，响应体 `traceId` 与响应头 `X-Trace-Id` 相同。排查时提供编号、请求路径及时间，避免转发令牌、凭证和签名链接。网关直接拒绝的请求可能没有业务响应体。

- 客户端用 HTTP 状态和 `code` 判断流程，展示 `detail`，能定位字段时按 `errors[].field` 标记表单并展示 `message`。嵌套路径如 `items[0].quantity` 从第 0 项开始。不要解析提示文案控制流程。
- 上传、导出及原件下载失败也读取 `application/problem+json`。导入请求已受理时仍需检查结果内的失败条数和逐行原因。HTTP 500 统一提示“系统繁忙，请稍后重试”。
- 申请开票需要全部签收、无进行中售后、有可开金额。现金订单按微信全额核销，账期订单按财务确认全额收款。条件不足返回 409 和对应提示。相同提交凭证和内容重试返回原申请号。读取他人或不存在的申请统一返回 404，不能据此区分单据归属。

### 6.4 微信支付回调例外

`POST /api/callback/v1/wechatpay/payments` 与 `/refunds` 面向微信支付平台，不返回 `ProblemDetail`，统一以原生 JSON 应答：`200` 为 `{"code":"SUCCESS","message":"成功"}`，失败为 `{"code":"FAIL","message":"已拒绝"}`。验签或请求头不合规返回 `401`（签名、时间戳或公钥序列号不匹配）或 `400`（报文结构无效、商户号或 AppID 不符），渠道未启用返回 `503`，数据库等未知异常返回 `500` 由微信重试；已核对为业务异常并转人工核对的通知仍应答 `200`，避免重试风暴。网关须原样转发请求体与 `Wechatpay-*` 请求头，详见[微信支付接入](../architecture/微信支付接入.md)。

小程序登录、支付与退款专用错误码：`76` 开头为会员登录、微信绑定与手机号核验（`76000001`–`76000011`），`72` 开头新增支付与退款渠道错误（`72000259`–`72000266`），含义见[微信支付接入](../architecture/微信支付接入.md)。

## 7. 并发控制与幂等

- **乐观锁**：支持编辑、启停或状态流转的资源必须携带 `version` 字段；服务端在 `UPDATE ... WHERE id = #{id} AND version = #{version}` 中校验，受影响行数为 `0` 时返回 `409`（`VERSION_CONFLICT`）。
- **请求幂等**：下单、发起支付、提交审批、批量导入等可重试写操作须声明幂等键（请求头 `Idempotency-Key` 或业务唯一请求号），服务端持久化去重并返回一致结果或明确冲突错误。

## 8. 变更兼容与文档同步

开发环境在 `/doc.html` 左上角先选客户端，再按中文业务模块查找接口。导入工具分别使用 `/v3/api-docs/admin`（管理后台）或 `/v3/api-docs/mini`（小程序）。第三方回调只进入 `/v3/api-docs` 汇总定义。业务路由和权限由应用控制，文档分组只影响展示。

- 按路径前缀选择客户端，控制器用中文业务名标注分组，操作摘要写明动作和对象，例如「查询购物车明细」。参数说明覆盖路径、请求头、查询条件、文件和嵌套请求体。对金额、日期、标识和状态说明单位、格式、可空性及枚举含义，提供虚构示例。
- 同名请求类型含义不同时指定独立模型名称。公共文档增强逻辑须对适用的分组和汇总同时生效。联调时分别核对员工和会员认证及免登录操作。
- `MallApiDocumentationTest` 随后端自动检查运行，核对分组覆盖、认证方式、中文标签与摘要、请求字段说明及关键交易约束。网关同步更新允许的定义路径并验证未知路径不被转发。

- 新增或修改接口必须同步更新 OpenAPI 注解（`@Tag`、`@Operation`、`@Schema`、`@ApiResponse`）。
- 删除字段、收紧校验、修改类型或错误码前，必须先评估管理 Web 与小程序受影响的调用方，在 PR 中注明过渡方案与发布顺序。

### 小程序前端接入指南维护

新增、修改、废弃或删除小程序接口时，由负责该功能的后端开发人员核对[小程序前端接入指南](../architecture/小程序前端接入指南.md)，在同一 PR 中更新受影响的页面和操作。即使接口签名未变，身份权限、数据范围、状态与按钮条件、金额展示、异常恢复或跨端跳转发生变化时也要同步更新。

- 按页面说明入口与前置条件、请求方法和路径、调用顺序、关键字段来源、成功后的刷新与跳转、失败时的恢复方式。新增能力要同时修正原有缺口、原型差异及相关验收场景。
- 完整参数、响应模型和示例以 OpenAPI 为准，前端可任选 Swagger UI 或 Knife4j 查看。指南只解释页面如何使用契约。后端自测、跨模块核验步骤按需维护在联调清单中，前端接入所需规则应在指南中可查。
- 提交和评审时按受影响的页面核对实现与指南。区分源码已实现、环境已部署和真机已验收。仅调整内部实现且不影响调用或页面行为时无需修改指南。

### 商城业务异常编号

后台和小程序使用同一套异常定义。保留 HTTP 状态、原有大类 `code`、中文 `detail`、字段 `errors` 及 `traceId`。已细分的业务拒绝另带 `reason`（英文枚举名）及 `reasonCode`（八位数字字符串）。前端直接展示中文，不拼接内部名或编号。可选字段缺失时照常使用原有分类。网关、登录拦截、框架字段校验、未细分的依赖异常及未知系统错误不要求返回原因编号。500 不暴露内部原因。

| 编号前缀 | 定义 | 覆盖场景 |
|---|---|---|
| 71 | TradeError | 购物车、预结算、下单、支付准备、履约 |
| 72 | FinanceError | 账款、收付款、开票、退款和冲减 |
| 73 | SaleError | 在售商品、促销、折扣及导入 |
| 74 | ContractError | 模板、版本、签署及凭据 |
| 75 | CreditError | 账期设置、授信与退回 |
| 76 | CustomerError | 会员登录、微信绑定与手机号核验 |

编号显式分配，禁止使用枚举序号、文案哈希或复用历史编号。业务校验直接抛出对应异常，需要指出输入位置时使用 `field`。同一权限边界下无权读取和记录不存在不能通过细分原因暴露单据归属。

购物车清空时若版本过期，返回 409，`code=VERSION_CONFLICT`，`reason=CART_CLEAR_STALE`，`reasonCode=71000170`。先重新加载并请会员确认，不能去掉版本自动重试。
