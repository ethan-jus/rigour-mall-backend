# 首页 Banner 配置与小程序接入

本期提供管理 Web、后台接口和两个小程序公开 GET。正式小程序由客户端仓库接入。运营后台的手机预览只读，不创建订单。首页公告与热销推荐已另行实现，见[首页公告与热销](首页公告与热销.md)；历史发布快照不在本期范围。运行时 `/v3/api-docs` 的「首页 Banner 设置」「小程序首页轮播」为正式接口定义，以下示例仅说明调用方式。

## 小程序首页

首次打开、回到前台、用户刷新时请求 `GET /api/mini/v1/home/banners`。无需登录，无需发送员工令牌。只渲染服务端返回的顺序，ID 始终保留为字符串。

```json
{
  "intervalSeconds": 5,
  "serverTime": "2026-12-20T02:00:00Z",
  "nextChangeAt": "2026-12-31T16:00:00Z",
  "items": [{
    "id": "910001",
    "title": "活动标题",
    "subtitle": null,
    "imageUrl": "https://images.example.invalid/public/banner/example.webp",
    "endAt": "2026-12-31T16:00:00Z"
  }]
}
```

- `items` 为空或所有图片失败时展示不可点击的商城品牌图，不生成演示活动。单图可点、静态展示。多图支持滑动、分页点和自动切换，跳过加载失败的图片，切换周期为 `intervalSeconds × 1000` 毫秒。仅有 3、5 秒两种值，缺省用 5 秒。
- `nextChangeAt` 是当前有效目标对应的最近开始或截止时刻，可能为空。按响应中的服务端时间计算等待时长，并扣除请求耗时，避免设备时钟偏差。前台最多 60 秒重新获取一次。后台暂停轮播和定时器，前台刷新后再启动。请求失败展示品牌图和重试入口，不延长已过期活动。
- 上架与排期独立。生效范围为 `startAt ≤ now < endAt`。任何目标失效的活动会隐藏，恢复且仍在排期内会自动重新出现，不需要再次上架。小程序首页通过 Redis 缓存候选记录 30 秒，运营变更提交后失效。每次请求实时判断排期、图片、跳转目标及轮播间隔，详情直接读库。
- 图片来自通用公桶的 HTTPS 域。微信后台需配置商城 API 的 request 合法域名和图片的 downloadFile 合法域名，验证证书链及匿名 GetObject。不要向图片域转发商城鉴权头。

## 活动详情与底部按钮

点轮播图时用字符串 ID 打开客户端内部活动详情页，请求 `GET /api/mini/v1/home/banners/{id}`。点击底部按钮前**再次请求同一详情**，比对最新 `type`、`categoryCode`、`saleProductNo`。目标变化先更新展示并请用户再次点击，失效时停止跳转。旧链接 404 统一提示“活动已结束或暂不可用”，返回首页并刷新。网络、目录或存储异常可重试，不沿用旧目标继续导航。

```json
{
  "id": "910001",
  "title": "活动标题",
  "subtitle": null,
  "imageUrl": "https://images.example.invalid/public/banner/example.webp",
  "content": "## 活动说明\n第一段\n\n- 注意事项",
  "endAt": "2026-12-31T16:00:00Z",
  "target": {
    "type": "LISTING",
    "categoryCode": "CAT-EXAMPLE",
    "saleProductNo": "SAL-1797318959499",
    "buttonText": "查看商品 · 示例商品"
  }
}
```

头图与首页共用。空副标题不占位。正文只渲染原生文本组件，禁用 HTML、脚本、外部图片和自定义路径。将 CRLF、CR 归一为 LF，逐行去首尾空白，按以下规则组块。

| 内容 | 处理 |
|---|---|
| 空行 | 结束当前段落或列表 |
| 一至三个 `#` 后跟空白和文字 | 一至三级标题 |
| `-` 或 `*` 后跟空白和文字 | 列表项，连续项合并 |
| 其他行 | 连续行合并为段落，保留行间换行，文本转义 |

底部使用服务端 `buttonText`。客户端只允许以下三种内部路由。业务编码放入实际请求前按 URL 组件编码。落地页仍需重新校验，异常时阻止购买并提示刷新。

| type | 必需字段 | 落地页和承接接口 |
|---|---|---|
| ALL_CATEGORIES | 两个编码均空 | 品类首页，`GET /api/mini/v1/catalog/categories` |
| CATEGORY | categoryCode，货架编号为空 | 确认品类仍在公开列表，再访问 `GET /api/mini/v1/catalog/products?categoryCode=...` |
| LISTING | categoryCode 和 saleProductNo | `GET /api/mini/v1/catalog/products/{saleProductNo}`，详情编号、品类均匹配且 buyable 为真才能继续 |

公开品类须至少具备一条有效在售货架。商品校验复用小程序渠道、货架、商品、SKU、品类及上级的可见性，额外要求有效售价。buyable 不代表实时库存。配置和读取通过 ListingCatalog 批量核对货架，保存时在上传前和短事务内重新校验。服务故障不写回下架标记。

## 管理 Web 联调

进页、回前台和手动刷新时各发一次 `GET /api/admin/v1/system/dicts?codes=operations_banner_status,operations_banner_display_phase,operations_banner_target_type`，只取启用项。分组和编码见[公共字典](../development/master-data-dictionaries.md#首页-banner)。仅有 Banner 页面查看权也可读取，无须字典管理权。管理页统计、列表、查看和编辑共享名称，跳转选项按接口顺序显示。缺项时提示重试、回显原编码，不提供失效或未知类型。字典暂不可用时保留查看、下架能力。小程序不请求员工字典。

下表使用 `/api/admin/v1` 前缀。所有接口都需要有效员工 Bearer 会话、`banners` 页面和全局 ALL 范围。动作列省略 `banners.` 前缀。运营管理员在已有页面全局授权时默认分配六项，超级管理员沿用现有全量机制，其他角色逐项显式授权。

| 方法与路径 | 额外动作 | 请求和结果 |
|---|---|---|
| GET /banners | 无 | page 默认 1，size 默认 20、最大 100，返回 items、total、page、size、summary、serverTime、nextChangeAt |
| GET /banners/{id} | 无 | 查完整配置，含正文、版本和失效原因 |
| GET /banners/targets/categories | create 或 edit | 当前公开品类数组 |
| GET /banners/targets/listings | create 或 edit | categoryCode 必传，keyword 可选，按 page、size 分页，返回品类编码、货架编号和商品名称 |
| POST /banners | create | 请求头 Idempotency-Key 为 UUID，表单含 config 和 image，201 返回字符串 id |
| PUT /banners/{id} | edit | 完整 config 含 version，省略 image 保留已核实的原图 |
| PUT /banners/{id}/visibility | visibility | JSON 传 version 与布尔 enabled |
| PUT /banners/{id}/position | reorder | version、direction（UP 或 DOWN）、neighborId、neighborVersion |
| DELETE /banners/{id}?version=... | delete | 逻辑删除待上架或已下架记录 |
| GET /home/banner-interval | 无 | 返回 intervalSeconds、version |
| PUT /home/banner-interval | interval | JSON 传 version、intervalSeconds，保留热销设置 |

除新增外的成功写入返回 204。新增和编辑使用 multipart/form-data，config 必须是 application/json 部分，image 为一张不超过 8 MiB 的 JPEG、PNG 或 WebP 文件。服务端按真实内容判断格式，解码内存保护上限为 3200 万像素，无固定宽高比。图片只在保存时上传，不接受任何文件 ID、对象键、外链、上架标记或客户端路径。编辑时未传副标题即清空，不适用的编码省略或传 null。新增 config 示例如下。

```json
{
  "title": "活动标题",
  "subtitle": null,
  "content": "# 介绍\n- 规则",
  "targetType": "ALL_CATEGORIES",
  "categoryCode": null,
  "saleProductNo": null,
  "startAt": "2026-12-20T00:00:00+08:00",
  "endAt": "2027-01-01T00:00:00+08:00"
}
```

标题、可选副标题、独立必填正文分别最多 100、300、20000 个 Unicode 码点。排期按上海时间录入，开始严格早于结束，传带时区的 RFC 3339 整秒时间，写入 UTC。服务端返回 UTC 时间，页面按上海时区展示。

- 管理状态为 PENDING、ENABLED、DISABLED，展示阶段为 PENDING、SCHEDULED、ACTIVE、ENDED、INVALID、DISABLED。统计覆盖全部未删除记录，visible 为当前实际展示数。到期不改上架标记。已上架必须先下架再编辑或删除。历史上架时间未知的旧行不补造时间，首次人工下架后按未有上架时间的规则归入待上架。
- 新增在末尾。列表 previous、next 跨页提供相邻 ID 和版本，移动用当次列表返回值。服务端锁定单例设置复核全局顺序，处理原有同序值，双方版本递增。间隔版本独立。编辑、删除、状态流转均受当前版本保护。
- 同一员工的新增键在逻辑删除后也不复用。重复键 409，网络结果不明先刷新列表核实，不生成新键盲目重发。审计成功记录随业务一起提交，失败审计沿用 StaffPlatform。审计不保留整篇正文和图片。
- 错误采用 application/problem+json。400 常见 VALIDATION_FAILED、INVALID_PARAMETER、INVALID_IMAGE，可读 errors 中的 field。401 登录失效，403 权限不足，404 找不到或已不可见，409 VERSION_CONFLICT、STATE_CONFLICT 或 DUPLICATE_RESOURCE 需刷新。413 文件超限，502 OBJECT_STORAGE_UPSTREAM_FAILURE，503 OBJECT_STORAGE_UNAVAILABLE。网关先行拒绝超限请求时响应体可能由网关生成。

## 上线前检查与回退

1. 先检查部署基线的迁移版本号、执行记录及权限冲突。以下只读 SQL 供获得目标环境授权的发布人员核对。

```sql
SELECT id, banner_interval_sec, hot_recommend_mode, default_sales_threshold, version
FROM operations_home_setting WHERE deleted = 0;
SELECT id, code, scope_kind, deleted FROM iam_permission
WHERE id = 1021 OR id BETWEEN 2251 AND 2256 OR code LIKE 'banners.%';
SELECT role_id, permission_id, data_scope, deleted
FROM iam_role_grant WHERE permission_id BETWEEN 2251 AND 2256;
SELECT target_type, enabled, COUNT(*) AS total
FROM operations_banner WHERE deleted = 0 GROUP BY target_type, enabled;
SELECT id, dict_code, deleted FROM sys_dict_type
WHERE id IN (310, 311, 312)
   OR dict_code IN ('operations_banner_status', 'operations_banner_display_phase', 'operations_banner_target_type');
SELECT id, dict_type_id, dict_code, item_code, deleted FROM sys_dict_item
WHERE dict_type_id IN (310, 311, 312)
   OR dict_code IN ('operations_banner_status', 'operations_banner_display_phase', 'operations_banner_target_type')
   OR id BETWEEN 31001 AND 31003 OR id BETWEEN 31101 AND 31106 OR id BETWEEN 31201 AND 31203;
```

2. 预留字典组和项须无占用，遇到自定义编码、孤立项或主键冲突先核实来源，不能覆盖或直接删除。核实 1021 为有效的全局 banners 页面，2251 至 2256 及动作码未占用且没有悬空授权。多条有效首页设置时先由业务确认唯一有效记录。单条原样保留，无有效记录时初始化为 5 秒。旧 Banner 不按名称猜测、不读取 target_url，缺字段或图片归属不清的记录先下架、编辑完善后再上架。
3. 核对 `MALL_COS_PUBLIC_ENABLED`、公桶和区域、受限身份、`MALL_COS_PUBLIC_FILE_DOMAINS` 包含 banner、`MALL_COS_PUBLIC_FILE_PREFIX` 使用本环境独立素材目录、`MALL_COS_PUBLIC_DELIVERY_BASE_URL` 为 HTTPS。公桶商品前缀 `MALL_COS_PUBLIC_KEY_PREFIX` 仍需独立配置。详见[文件存储约定](../development/file-storage.md)。仅在素材目录按策略允许匿名读，禁用列举和匿名写。已获取的公开直链或外部缓存可能在下架后仍可访问，禁止保密素材。网关和上游代理对新增、编辑放行 9 MiB 表单。
4. 关闭应用自动迁移，暂停字典维护和 Banner 写入。首阶段使用独立迁移账号，在本次发布版本仓库根目录执行 `flyway -locations=filesystem:mall-application/src/main/resources/db/migration -target=202612161101 migrate`，连接配置通过受管环境注入。现有 `api migrate` 会执行全部迁移，不能直接用于分阶段发布的第一步。如只能一次迁移，在执行前隔离所有旧节点的 `/api/admin/v1/system/dicts` 及全部子路径，直至新节点接管。执行 [V202612161101](../../mall-application/src/main/resources/db/migration/V202612161101__operations_home_banners.sql)，保留 image_key、target_id、target_url。新增六个业务字段、员工新增防重键和排序、引用、单例索引。大表先估算建索引耗时与元数据锁窗口。MySQL DDL 隐式提交，失败时核对真实已生效结构及 Flyway 记录后再处理，不盲目重复执行。
5. 逐台摘流、更新后端，检查 readiness、公开目录及轮播。旧节点将未识别分组视为普通字典，必须确认所有接收字典请求的节点都已具备 Banner 分组鉴权和固定项保护，才能开放新字典。分阶段时此时通过 `flyway -locations=filesystem:mall-application/src/main/resources/db/migration -target=202612161102 migrate` 执行 [V202612161102](../../mall-application/src/main/resources/db/migration/V202612161102__operations_banner_dictionaries.sql)。全新空库无旧节点时可连续执行两份迁移。
6. 复核三组共 12 项，只有 Banner 全局查看权限的账号可读不可维护，只有字典维护权的账号批查应返回 403。用具备两类权限的账号改名、调整排序并刷新核对。恢复写入，发布管理 Web，检查图片、保存、换图、上下架、顺序、间隔、清理与审计。客户端完成真机验收后再开放入口。
7. 异常先下架受影响活动，关闭客户端入口，回退 Web。保留迁移、授权和兼容列，数据修正使用前向迁移。回退后端前须把 `/api/admin/v1/system/dicts` 及全部子路径（含 `/manage`）仅路由至保留上述权限保护的节点。如无兼容节点则临时隔离整条字典路径，其他依赖字典的页面也会受影响。验证 403 与固定项保护后才恢复路由。逻辑删除不保证保留素材，不支持完整版本回放。

换图或删除将退役图片登记到 sys_outbox_event 的 BANNER_IMAGE_CLEANUP 事件。提交后先核对引用和文件归属，再于事务外删除，失败每分钟扫描到期任务，领取后有 5 分钟重试间隔。上传成功但短事务失败也会登记补偿，先等对应写事务结束。若数据库不可用、进程在上传与登记间中断，需对照文件 ID、归属、未删 Banner 的 image_file_id 与 image_key 人工核查。未能核实的对象不得删除。清理故障检查如下。

```sql
SELECT id, aggregate_id, payload_json, retry_count, next_retry_at
FROM sys_outbox_event
WHERE event_type = 'BANNER_IMAGE_CLEANUP' AND status = 'PENDING' AND deleted = 0
ORDER BY next_retry_at, id LIMIT 20;
```

## 客户端真机验收记录

客户侧实际页面路径由小程序路由表确定。以下每项分别记录 Android、iOS 机型、微信版本、构建号、结果与截图。当前尚无正式客户端验收记录。

- [ ] 微信合法域名和 TLS 正常，真实 JPEG、PNG、WebP 图片可匿名加载，图片请求不带鉴权信息。
- [ ] 空列表显示不可点击品牌图，单张静态，多张轮播、分页点、手势和 3 秒或 5 秒切换均正确。
- [ ] 点击进入独立图文详情，长正文可滚动，空副标题不留白，按钮不遮挡安全区。
- [ ] 三种目标均经详情二次校验，品类、货架编号与归属一致。目标切换、停售、上级品类停用及恢复符合预期。
- [ ] 开始前一秒、开始整点、截止前一秒及截止整点的展示正确。人工下架、过期旧链接和前后台恢复及时刷新。
- [ ] 部分坏图、全部坏图、断网、弱网、超时、刷新重试均不会进入过期活动，恢复后能重新浏览。
