# 瑞盖体育商城后端

负责商城后台及小程序所需的服务端能力，采用模块化单体、多实例部署。模块最终构建为一个可执行 JAR 与应用镜像，模块之间使用 Java API。

本仓库是可直接用 IntelliJ IDEA 打开的 Maven 多模块工程。唯一启动类是 [MallApplication](mall-application/src/main/java/com/rigour/mall/MallApplication.java)。

从[项目文档导航](docs/README.md)查找开发规范、架构说明和库表设计。了解下单归属、分批履约、备货验收及各模块实现范围，请先读[一期业务指南](docs/business/README.md)。

团队评审使用[四页开发架构图](docs/architecture/商城开发架构.pdf)，包含系统分层、双主机部署、模块协作及订单履约。需要调整模块边界时可编辑 [draw.io 图源](docs/architecture/商城开发架构.drawio)。

关联仓库：[rigour-mall-admin-web](https://github.com/ethan-jus/rigour-mall-admin-web)。

[01 综合看板](docs/business/综合看板.md) 提供只读经营统计、分仓待出库和履约行核验接口，沿用现有菜单、业务权限及仓库授权范围。

## 本地启动

在后端仓库根目录执行以下命令。Docker 负责数据库、缓存和应用。开发凭据只在本机生成，重复初始化会保留现有值。

```sh
./scripts/init-local.sh
docker compose up -d --build --wait
curl -fsS http://127.0.0.1:8080/actuator/health
```

两个仓库位于同一父目录时，可在这里执行 `docker compose -f compose.full.yaml up -d --build --wait`，同时启动[管理 Web](http://127.0.0.1:8180)。本地员工账号可通过本目录 `.env` 的 `MALL_DEV_USERNAME` 指定，默认使用 `developer`。初始密码取自同一文件的 `MALL_DEV_PASSWORD`。首次使用空的本地库时引导创建该账号。修改密码后使用员工的新密码登录。

**IDEA 开发。** 打开根 [pom.xml](pom.xml)，选择下表中的 Temurin 25 作为项目 SDK。在刚使用完整容器环境后，先执行 `docker compose -f compose.full.yaml down` 释放端口。以下命令只启动数据服务，随后用同一套配置启动 JAR；IDEA 的 MallApplication 运行配置也可设置相同的环境变量。

```sh
./scripts/init-local.sh
docker compose up -d --wait mysql redis
set -a
. ./.env
set +a
./mvnw -pl mall-application -am package -DskipTests
SPRING_PROFILES_ACTIVE=local java -jar mall-application/target/mall-application.jar
```

默认仅监听本机，后端 8080、MySQL 33306、Redis 36379。数据库迁移位于 [db/migration](mall-application/src/main/resources/db/migration)，本地仅在显式设置 `MALL_RUN_MIGRATIONS=true` 时自动执行。空库须先迁移再启动，测试使用独立临时容器。Docker 运行时启动后，执行 `./mvnw verify` 即可编译、验证架构约束并跑完整 HTTP 集成测试。在使用 OrbStack 且 Testcontainers 未自动找到套接字的 Mac 上，可为此命令设置 `DOCKER_HOST="$(docker context inspect --format '{{.Endpoints.docker.Host}}')"` 与 `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`。

## 在线接口文档

IDEA 同步 Maven 后，使用 `local` 或 `dev` 配置启动应用。访问 [Knife4j](http://localhost:8080/doc.html) 或原有的 [Swagger UI](http://localhost:8080/swagger-ui/index.html)。两个页面共用 springdoc 生成的 [OpenAPI JSON](http://localhost:8080/v3/api-docs)。Knife4j 只加载页面资源，在线调试仍需相应业务权限。

启用生产配置（`prod` 或 `production`）时关闭文档页面与接口定义，包括混合配置。开发环境在左上角选择客户端分组。两个分组独立声明 HTTP Bearer 认证，[汇总文档](http://localhost:8080/v3/api-docs) 仍包含微信支付回调。

| 分组 | 登录接口 | 授权名称 |
| --- | --- | --- |
| [管理后台](http://localhost:8080/v3/api-docs/admin) | `POST /api/admin/v1/auth/login` | `adminBearer` |
| [小程序](http://localhost:8080/v3/api-docs/mini) | `POST /api/mini/v1/auth/wechat` | `miniBearer` |

登录后取响应中的 `accessToken`。Knife4j 5 在受保护接口的「在线调试 → Headers → Auth」填 `Bearer <accessToken>`，将占位符替换为本端令牌。Swagger UI 在「Authorize」只填令牌值。Knife4j 的「全局参数」会跨组共享，请勿在这里保存 Authorization。登录及公开查询接口无需填写。

开发环境在管理端地址后加 `/doc.html`。后端和管理端镜像都需更新，管理端 Nginx 将文档页面、资源和定义转发到同一个 API 服务。若出现管理端首页，请核对网关转发规则。

## 鹰眼设备

[只读查询、权限与联调说明](docs/architecture/鹰眼设备只读查询.md) 覆盖后台的台球俱乐部、设备和用户活动。发布时执行 V202612161530 并配置台球服务地址和独立密钥。未配置时仅鹰眼接口返回服务不可用。

## 首页 Banner

[运营接口、客户端接入与发布验收](docs/architecture/首页Banner.md) 覆盖小程序首页轮播和独立图文详情。管理端通过全局 `banners` 页面和六项操作权限维护，使用独立的 `banner` 公桶素材域。上线前核对首页设置、IAM 权限及[三组固定字典](docs/development/master-data-dictionaries.md#首页-banner)，按[分阶段发布说明](docs/architecture/首页Banner.md#上线前检查与回退)先执行 V202612161101，后端全部升级后再执行 V202612161102。本次混合版本发布不能直接套用默认全量迁移流程。接口定义见运行时 `/v3/api-docs`。

[首页公告与热销推荐](docs/architecture/首页公告与热销.md) 复用同一页面、权限和首页设置，页面内提供公告与热销两个页签。发布前按顺序执行 V202612211850、V202612211851、V202612211852，并核对权限 2257 至 2266 及[五组固定字典](docs/development/master-data-dictionaries.md#首页公告与热销推荐)。

## 微信登录与支付

[微信支付接入](docs/architecture/微信支付接入.md) 覆盖小程序微信登录与手机号快速验证、现金单微信支付（普通 JSAPI，直连商户，微信支付公钥模式）、支付与退款回调、超时关单渠道适配、原路退款及管理端失败重试。渠道默认关闭，未配置时应用正常启动，相关接口返回明确的未开通错误（503）。

- 配置项位于 `mall.wechat.mini.*`、`mall.wechat.pay.*` 与 `mall.finance.refund.cancellation.enabled`，对应环境变量 `MALL_WECHAT_MINI_*`、`MALL_WECHAT_PAY_*`、`MALL_FINANCE_REFUND_CANCELLATION_ENABLED`，已写入 `application.yml` 与各 `compose*.yaml` 占位。启用支付时 `MALL_WECHAT_PAY_*` 与小程序 AppID、AppSecret 必须全部就绪且 AppID 一致，否则启动失败。
- 发布时先执行 `V202612221000__refund_retry_permission.sql`，登记 `orders.refundRetry`（权限 id `28109`）并按 `orders.afterSaleReview` 授予现有角色；不修改表结构。回调入口 `/api/callback/v1/wechatpay/{payments,refunds}` 须公网 HTTPS 可达并原样转发请求体与 `Wechatpay-*` 请求头。
- 已付未发整单撤销退款需显式开启 `MALL_FINANCE_REFUND_CANCELLATION_ENABLED=true`。真实商户参数到位前不开启 `MALL_WECHAT_PAY_ENABLED`，联调步骤见该文档第 10 节。

## 商城文件联调

后端通过构造器注入 [`FileStorage`](mall-foundation/src/main/java/com/rigour/mall/foundation/FileStorage.java)。新增业务时，在服务端选定 `Bucket`，用 `Owner(模块名, 业务ID)` 指定归属。组件自动生成目录和文件名，无需在 COS 建目录、登记模块或修改部署配置。

| 文件用途 | 服务端选择 | 开发环境父目录 | 生产环境父目录 | 读取方式 |
| --- | --- | --- | --- | --- |
| 轮播图、活动海报等公开素材 | `Bucket.PUBLIC` | `dev/public/` | `prod/public/` | 持有链接即可读取 |
| 证照、合同、凭证等受限附件 | `Bucket.PRIVATE` | `dev/mall/private/` | `prod/mall/private/` | 业务鉴权后签发 5 分钟链接，或由服务端下载 |

例如活动海报会写入 `dev/public/campaign/yyyy/MM/dd/<UUID>.png`。模块名须匹配 `[a-z][a-z0-9_-]{0,47}`，业务 ID 为正整数。模块名和可见性由后端固定，禁止直接使用前端传入的桶、路径或身份。敏感文件只用私桶。

```java
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.*;

// 用例已注入 FileStorage files，已校验员工权限、业务归属、图片内容和大小。
var owner = new Owner("campaign", campaignId);
var upload = new Upload(Bucket.PUBLIC, owner, Uploader.STAFF, staffId,
        "poster.png", "image/png", image.getSize());
long fileId;
try (var input = image.getInputStream()) {
    fileId = files.upload(upload, input).id();
}
String url = files.downloadUrl(owner, fileId);

// 私有附件同样调用 files.upload，按实际文件校验类型和大小。
var proofOwner = new Owner("payment_proof", paymentId);
var proofUpload = new Upload(Bucket.PRIVATE, proofOwner, Uploader.STAFF, staffId,
        "proof.pdf", "application/pdf", proof.getSize());
try (var input = proof.getInputStream()) {
    long proofId = files.upload(proofUpload, input).id();
    // 业务表保存 proofId，预览时重新鉴权并调用 files.downloadUrl(proofOwner, proofId)。
}
```

文件传输在数据库事务外执行。会员上传用 `Uploader.CUSTOMER` 和登录会员 ID。读取、下载和删除前均须校验业务权限，可调用 `files.metadata(owner, fileId)`、`files.list(owner)`、`files.download(owner, fileId, outputStream)` 和 `files.delete(owner, fileId)`。私有签名地址不入库、不写日志。已有商品图沿用 `<环境>/catalog/listings/`，历史文件不用移动。详见[父目录授权、批量删除与失败重试](docs/development/file-storage.md)。

前端同事可以使用已配置 COS 的共享开发 API。在管理 Web 仓库将 `MALL_API_TARGET` 设为团队的开发后台地址，再启动 `npm run dev`。在售商品页通过 `POST /api/admin/v1/catalog/listing-images` 上传，须用有在售商品新增或编辑权限的员工账号登录。浏览器无需腾讯云密钥。

后端同事在 `local` 环境指定开发公桶图片前缀和 HTTPS 交付域名后可预览已有商品图。本地上传、下载和删除需要相应目录的开发凭据。如果需要在本地调试签名请求，请使用个人受限的开发凭据，按[图片和附件配置](docs/architecture/在售商品接口实现.md#图片和附件)注入。请勿复制整份服务器环境文件。

## 俱乐部坐标和等级

新增、编辑俱乐部时，后台拼接行政区划和详细地址，按以下环境变量调用一家地图服务。请在 IDEA 运行配置或部署环境中注入服务端密钥。

| 环境变量 | 用途 |
|---|---|
| `MALL_CLUBS_GEOCODING_PROVIDER` | 默认 `tianditu`，显式设为 `amap` 才调用高德 |
| `MALL_CLUBS_GEOCODING_TIANDITU_KEY` | 天地图服务端密钥 |
| `MALL_CLUBS_GEOCODING_AMAP_KEY` | 高德 Web 服务密钥 |

同一地址的预览和保存短时复用结果。未配置密钥或解析失败时，页面提示并允许留空保存，不自动切换服务商。地址未变且已有坐标时沿用原值。批量导入和历史数据不主动调用地图服务。

等级每分钟按列表已购金额核对一次，只自动升级。IDEA 使用 `dev` 且关闭全局调度时，可在本地配置中设置 `mall.clubs.local-level-sync=true` 单独开启俱乐部等级核对。

## 模块与首条可运行链路

| 模块 | 开发责任 |
|---|---|
| mall-application | HTTP 入口、安全、用例编排、迁移脚本、集成和架构测试，打可执行 JAR |
| mall-foundation | 模块共享的技术类型 |
| mall-identity / mall-customer | 员工与会员身份、数据范围 / 俱乐部、成员与负责人授权 |
| mall-catalog / mall-trade | 商品、SKU、价格规则 / 下单、报价快照、签收与订单状态 |
| mall-credit / mall-contract | 额度、预占与账期 / 合同版本、签署与生效 |
| mall-supply | 采购、验收、库存、调拨、出库、发货批次 |
| mall-finance / mall-aftersale | 支付、核销、发票、应收应付 / 退换申请与结果 |
| mall-support | 客服工单与会话、知识库、接待设置和客户确认接口 |
| mall-operations / mall-hawk | 首页内容、运营查询 / 设备、续租和报修 |

跨模块用例由 mall-application 调用各模块的 `api` 包。模块私有的 Mapper 和数据库实现放在本模块 `internal` 包中。业务域之间没有直接 Maven 依赖。员工认证、系统管理、菜单和授权由 mall-identity 实现。账号、角色、授权单元及审计保存在 MySQL。客服 FAQ、仓库、库存、调拨和备货均已接入员工认证。仓库迁移预置[全国行政区划](docs/architecture/行政区划.md)，无需联网获取。具体的迁移、授权和商品前置条件见[仓库与备货](docs/architecture/仓库与备货.md)。

| 路径 | 行为 |
|---|---|
| `POST /api/admin/v1/auth/login`、`POST /api/admin/v1/auth/logout` | JSON 登录与退出，Bearer 令牌保存在 Redis |
| `GET /api/admin/v1/auth/me` | 当前员工、角色、动态仓库菜单及操作数据范围 |
| `/api/admin/v1/supply` | 业务仓、覆盖范围、商品选择、库存批次、调拨及签收 |
| `/api/admin/v1/stock-plans`、`/api/admin/v1/arrivals` | 备货申请、审批、采购导出、发货和分批验收 |
| `/api/admin/v1/system/{accounts,roles,menus,logs}` | 账号管理、角色授权、菜单维护、审计与受控导出 |
| `GET /api/admin/v1/support/faqs`、`POST /api/admin/v1/support/faqs` | 员工查询、新增常见问题，新增默认启用，默认不设为快捷 |
| `PUT /api/admin/v1/support/faqs/{id}`、`DELETE /api/admin/v1/support/faqs/{id}?version=…` | 编辑提交问题、回答、分类、enabled、shortcut 和 version。删除按版本逻辑移除 |
| `PUT /api/admin/v1/support/faqs/{id}/visibility` | 提交 `version` 和 `enabled`，旧版本返回 409 |
| `/api/admin/v1/support/tickets`、`/api/admin/v1/support/settings` | 员工查询、接单、分配、回复、备注、提交结果和设置，见[请求及权限](docs/business/客服与平台.md#工单接口) |
| `/api/mini/v1/support/tickets`、`GET /api/mini/v1/support/settings` | 登录会员提交和查询本人咨询、追问、确认和重开，以及接待信息 |
| `GET /api/mini/v1/support/faqs` | 公开的已启用 FAQ，只返回分类、问题和回答。传 `shortcutOnly=true` 仅取快捷问题 |

可从 [FAQ 公开接口](mall-support/src/main/java/com/rigour/mall/support/api/FaqDirectory.java)、[HTTP 控制器](mall-application/src/main/java/com/rigour/mall/web/admin/AdminFaqController.java)和[集成测试](mall-application/src/test/java/com/rigour/mall/FaqWorkflowTest.java)跟读一遍请求走向。员工账号、角色、菜单、审计和数据权限的接口与表结构见[后台菜单与权限](docs/architecture/后台菜单与权限.md)。

## 共享开发环境部署

[compose.dev.yaml](compose.dev.yaml) 运行管理 Web 和后端。后端使用开发机共享网络中的 MySQL、Redis，连接商城专用库和 Redis ACL 账号。Web 默认监听开发机回环地址 `127.0.0.1:18180`，可通过 SSH 转发访问。接入 HTTPS 网关时设置 `MALL_COOKIE_SECURE=true`。

`/actuator/health` 通过商城业务使用的 `StringRedisTemplate` 执行 Redis `PING`，无需开放 `INFO` 权限。仅收到 `PONG` 时 Redis 检查通过，连接异常、无权执行或其他返回值均为 `DOWN`。业务键读写权限还需通过登录等流程验证。就绪探针仍检查应用就绪状态和数据库。

将两个仓库对应提交构建好的 Linux 镜像填入 `MALL_API_IMAGE`、`MALL_WEB_IMAGE`。数据库、Redis 和现有网络的变量名见 Compose 文件。配置保存在服务器的 `config/dev.env` 中，文件权限设为 `0600`。首次在空库中创建员工时临时设置 `MALL_BOOTSTRAP_USERNAME` 和 `MALL_BOOTSTRAP_PASSWORD`，成功登录后移除并重新创建 API 容器。

在发布目录使用开发库迁移账号执行下面的第一条命令，再使用商城运行账号启动服务。两步可以分别指定受限的环境文件。

```sh
docker compose --env-file ../../config/migrate.env -f compose.dev.yaml run --rm --no-deps mall-api migrate
docker compose --env-file ../../config/dev.env -f compose.dev.yaml up -d --wait
```

## 双实例部署

[compose.host.yaml](compose.host.yaml) 用于一台应用主机。A、B 各运行一份，相同 `MALL_API_IMAGE` 指向同一发布镜像摘要，两台连接同一私网 MySQL 和 Redis。各节点的 `MALL_NODE_IP` 指向本机私网地址。凭据由目标环境注入，Redis 默认 TLS。把实际网关来源的 IP/CIDR 注入 `MALL_TRUSTED_PROXY_CIDRS`，审计使用受信代理传递的客户端地址。缺省仅信任 IPv4 回环地址。网关转发配置在管理 Web 仓库的 `deploy/nginx.production.conf.example`。

1. 在测试环境验证镜像与迁移。以迁移账号在发布环境运行一次 `docker compose -f compose.host.yaml run --rm --no-deps api migrate`。
2. 从上游摘除 A，使用运行账号执行 `docker compose -f compose.host.yaml up -d --wait api`，验证 `/actuator/health/readiness` 和一个关键接口后恢复流量。
3. 对 B 重复同一步骤。员工令牌由 Redis 共享，副本间可以接续请求。回退时逐台切回上一个兼容的镜像摘要；数据库变更须支持新旧版本短暂共存。

首次向空库部署时，在一个应用节点注入 `MALL_BOOTSTRAP_USERNAME` 和高强度的 `MALL_BOOTSTRAP_PASSWORD`。引导账号只在空员工表上创建一次。完成首次登录和员工授权后，移除引导变量。应用节点使用同一套员工表与 Redis 令牌。生产环境的域名、证书、代理来源、数据库连接和外部渠道仍需在目标环境验收。

部署图中的 A、B 对应同一环境的两台主机。只有一台生产机时，多个进程可以支持逐个替换；整机容错需要第二台生产主机。开发环境拥有独立的数据库和凭据。

## 已确定技术基线

**2026-12-01** 生效，应用工程初始化采用以下版本。

## 后端依赖

全体业务模块共用一个 Maven 根 POM，构建一个可执行 JAR。本地开发和 CI 使用同一 JDK，通过 Maven Wrapper 执行 `./mvnw verify`。

| 直接选型 | 固定版本 | 工程约定 |
|---|---|---|
| Eclipse Temurin JDK | **25.0.5.1+2 LTS** | 编译目标 Java 25，构建与运行使用同一更新号 |
| Spring Boot | **4.2.0** | 使用 `spring-boot-starter-parent`，统一管理 Starter 和打包插件 |
| MyBatis-Plus | **3.5.19** | 使用 `mybatis-plus-spring-boot4-starter`，分页插件 `mybatis-plus-jsqlparser` 同版 |
| springdoc-openapi | **3.2.1** | 使用 `springdoc-openapi-starter-webmvc-ui` 生成 OpenAPI 文档 |
| Knife4j | **5.0.0** | 使用 `knife4j-openapi3-ui` 展示现有 OpenAPI 文档 |
| Maven / Maven Wrapper | **3.9.16 / 3.3.4** | Wrapper 固定 Maven 分发版本 |
| ArchUnit Core | **1.5.1** | 检查模块依赖与公开接口边界 |

下表列出框架实际带入的核心依赖。由 Spring Boot BOM（依赖版本清单）管理的组件在业务 POM 中只声明依赖。MyBatis 系列跟随 MyBatis-Plus Starter 升级。[Boot 4.2.0 BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.0/spring-boot-dependencies-4.2.0.pom) · [MyBatis-Plus Starter POM](https://repo.maven.apache.org/maven2/com/baomidou/mybatis-plus-spring-boot4-starter/3.5.19/mybatis-plus-spring-boot4-starter-3.5.19.pom)

| 用途 | 解析版本 | 版本来源 |
|---|---|---|
| HTTP、鉴权、参数校验 | Spring Framework **7.1.0**、Spring Security **7.2.0**、内嵌 Tomcat **11.0.27**、Hibernate Validator **9.1.6.Final** | Boot BOM |
| 持久层与 SQL 分页 | MyBatis **3.5.19**、MyBatis-Spring **4.1.0**、JSqlParser **5.4** | MyBatis-Plus |
| JDBC 与连接池 | MySQL Connector/J **26.10.0**、HikariCP **7.1.0** | Boot BOM |
| 数据库迁移 | Flyway Core 和 `flyway-mysql` 均为 **12.11.0** | Boot BOM |
| 后台认证 | Spring Security 与 Redis Bearer 令牌 | Boot BOM |
| 商品、仓库与备货文件 | Apache POI **5.5.1**、Apache Commons CSV **1.14.1** | 商品导入、入库预览、Excel 模板和单据导出 |
| 商品缓存 | Spring Data Redis **4.2.0**、Lettuce **7.8.0.RELEASE** | Boot BOM |
| JSON、日志、监控 | Jackson Core / Databind **3.1.8**、Logback **1.6.6**、Micrometer **1.18.0** | Boot BOM |
| 单元与集成测试 | JUnit Jupiter **6.1.3**、Testcontainers MySQL **2.0.5** | Boot BOM |

## 数据服务、部署与 CI

| 组件 | 版本 | 用途 |
|---|---|---|
| MySQL Community Server | **8.4.13.1 LTS** | InnoDB 交易库，容器标签 `mysql:8.4.13.1` |
| Redis Open Source | **8.2.11** | 多实例共享商品目录缓存，容器标签 `redis:8.2.11` |
| Nginx Open Source | **1.30.8 Stable** | 管理 Web 静态文件、HTTPS 和后端负载均衡 |
| Docker Engine / CLI / Compose 插件 | **29.10.1 / 29.10.1 / 5.8.1** | 两台主机分别用 Compose 运行同一版本的后端镜像 |
| 应用主机 | **Ubuntu Server 24.04 LTS** | 部署时记录系统镜像及应用镜像摘要 |
| GitHub Actions | **ubuntu-24.04**、`actions/checkout` **v7.0.1** | 现有仓库规范检查，Action 按提交 SHA 固定 |
| 后端构建 CI | `actions/setup-java` **v6.3.0** | 编译、架构检查与集成测试 |

## 集成验证范围

独立验证工程已通过 Java 25 打包启动、Flyway 迁移、MyBatis-Plus 分页与事务回滚、Redis 读写和 OpenAPI 文档生成。同一会话先访问 A 实例再访问 B 实例，B 能读到 A 写入的状态。真实支付回调、生产网关和滚动发布留待业务环境验收。

对象存储通过 JDK 25 HttpClient 调用腾讯云 COS REST API。支付、电子签约与物流的 SDK 版本在渠道接入时锁定。

## 开发协作

先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 和 [AGENTS.md](AGENTS.md)。使用功能分支提交 PR；远端只允许 Squash 合并，合并后自动删除源分支。

日常任务从 `develop` 建分支，向 `develop` 提 PR。两项 CI 通过后可合并，无需人工批准。合并后自动部署共享开发环境。验收通过后才向 `main` 提发布 PR，生产发布单独审批。GitHub 的 `main` 已启用分支保护。PR 需要另一位有写权限的同事批准，并通过 `repository-policy` 和 `backend-verify` 两项检查后才能合并。管理员同样受约束。详细规则见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 成员邀请

所有者可以在[成员管理入口](https://github.com/ethan-jus/rigour-mall-backend/settings/access)选择 Add people，按 GitHub 用户名或邮箱定向邀请；对方接受后获得协作写入权限。公开代码无需邀请即可阅读，该入口不是免邀请获得写权限的链接。

仓库为公开，代码、提交历史及 Actions 日志可被查看。未发布开源许可证，不代表授予任意使用或再分发权利。

## 供应商、品类与商品主档

先应用 Flyway 迁移 `V202612152070`，再启用配套接口和管理端。迁移增加主营品类编码，只回填名称唯一匹配的未删除品类。上线后用以下只读查询找出需人工选择品类的档案，保留原名称直至核实。

```sql
SELECT s.supplier_code, s.name, s.main_category_name, COUNT(c.id) AS candidates
FROM supply_supplier s
LEFT JOIN catalog_category c ON c.name = s.main_category_name AND c.deleted = 0
WHERE s.deleted = 0 AND s.main_category_code IS NULL AND TRIM(s.main_category_name) <> ''
GROUP BY s.supplier_code, s.name, s.main_category_name;
```

- 普通保存也检查状态和版本。供应商完整表单要求简称、18 位信用代码和供货明细。启停独立于合作状态，正式合作要求有效报价。导入新增默认为停止合作、停用，覆盖只改基础资料。前端回传报价 id、spuId、skuId，保留已有报价范围。历史空到期日按长期处理，新增或改写报价须填晚于上海当天的到期日。
- 品类和商品默认为草稿。新建商品、启用及上架选品校验启用和已发布的品类，可售且启用的商品至少有一个启用规格。已有上架记录不做批量下架。品类、供应商筛选分别保留原参数和新增的 mainCategoryCode 精确筛选。
- 管理端前缀 `/api/admin/v1`。GET `/catalog/products/supplier-matches` 按 productId 或新增时的 name 匹配合作供货商。GET `/catalog/products/stock` 仅按 warehouseDetail 的授权仓库汇总可用库存，无仓库范围时 available 为 false。
- `/master-data/{module}` 支持 suppliers、categories、products、clubs。参见[导入导出接入指南](docs/development/import-export.md)。俱乐部专项权限由 V202612171518 登记，导入额外支持 .xls 和 UTF-8 CSV。GET /template 和 POST /import 需要页面、.create 与 .import，GET /export 需要页面与 .export。迁移不自动给普通角色授权。POST 使用 multipart 的 file 字段，一份 xlsx 单表最多 2 MB、500 行，整批事务新增，失败返回出错行。GET /export 沿用列表筛选，最多 5 万条，排除银行账号、证照、信用代码、供应商联系人和成本价，俱乐部负责人电话脱敏。
- 回归入口为 `MasterDataWorkflowTest`、`CatalogListingWorkflowTest`、`CatalogListingImportWorkflowTest` 与 `CatalogPromotionWorkflowTest`。集成测试默认通过 Testcontainers 启动独立 MySQL 和 Redis。
