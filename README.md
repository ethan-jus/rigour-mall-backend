# 瑞盖体育商城后端

负责商城后台及小程序所需的服务端能力，采用模块化单体、多实例部署。模块最终构建为一个可执行 JAR 与应用镜像，模块之间使用 Java API。

本仓库已初始化协作规范与基础 CI，尚未创建应用工程或业务实现。

关联仓库：[rigour-mall-admin-web](https://github.com/ethan-jus/rigour-mall-admin-web)。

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
| Maven / Maven Wrapper | **3.9.16 / 3.3.4** | Wrapper 固定 Maven 分发版本 |
| ArchUnit Core | **1.5.1** | 检查模块依赖与公开接口边界 |

下表列出框架实际带入的核心依赖。由 Spring Boot BOM（依赖版本清单）管理的组件在业务 POM 中只声明依赖。MyBatis 系列跟随 MyBatis-Plus Starter 升级。[Boot 4.2.0 BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.0/spring-boot-dependencies-4.2.0.pom) · [MyBatis-Plus Starter POM](https://repo.maven.apache.org/maven2/com/baomidou/mybatis-plus-spring-boot4-starter/3.5.19/mybatis-plus-spring-boot4-starter-3.5.19.pom)

| 用途 | 解析版本 | 版本来源 |
|---|---|---|
| HTTP、鉴权、参数校验 | Spring Framework **7.1.0**、Spring Security **7.2.0**、内嵌 Tomcat **11.0.27**、Hibernate Validator **9.1.6.Final** | Boot BOM |
| 持久层与 SQL 分页 | MyBatis **3.5.19**、MyBatis-Spring **4.1.0**、JSqlParser **5.4** | MyBatis-Plus |
| JDBC 与连接池 | MySQL Connector/J **26.10.0**、HikariCP **7.1.0** | Boot BOM |
| 数据库迁移 | Flyway Core 和 `flyway-mysql` 均为 **12.11.0** | Boot BOM |
| 多实例会话 | Spring Session JDBC **4.2.0**，会话存于 MySQL | Boot BOM |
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
| 后端构建 CI | `actions/setup-java` **v6.3.0** | 应用工程初始化时配置 Temurin 与 Maven 构建 |

## 集成验证范围

独立验证工程已通过 Java 25 打包启动、Flyway 迁移、MyBatis-Plus 分页与事务回滚、Redis 读写和 OpenAPI 文档生成。同一会话先访问 A 实例再访问 B 实例，B 能读到 A 写入的状态。真实支付回调、生产网关和滚动发布留待业务环境验收。

支付、对象存储、电子签约与物流的 SDK 版本在渠道接入时锁定。

## 开发协作

先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 和 [AGENTS.md](AGENTS.md)。使用功能分支提交 PR；远端只允许 Squash 合并，合并后自动删除源分支。

当前检查为 `repository-policy`，仅检查仓库规范，不代表应用已编译或业务测试已通过。

**仓库已公开，main 分支保护已启用。** 所有变更必须通过 PR，由另一位有写权限的同事批准，且 GitHub Actions 的 `repository-policy` 检查通过后才能合并；管理员同样受约束。详细规则见 CONTRIBUTING.md。

## 成员邀请

所有者可以在[成员管理入口](https://github.com/ethan-jus/rigour-mall-backend/settings/access)选择 Add people，按 GitHub 用户名或邮箱定向邀请；对方接受后获得协作写入权限。公开代码无需邀请即可阅读，该入口不是免邀请获得写权限的链接。

仓库为公开，代码、提交历史及 Actions 日志可被查看。未发布开源许可证，不代表授予任意使用或再分发权利。
