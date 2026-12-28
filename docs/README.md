# 商城项目文档

第一次接手业务，先看[一期业务指南](business/README.md)。准备修改接口或库表时，再查对应模块的实现、契约和迁移。

| 要解决的问题 | 从这里开始 |
| --- | --- |
| 一期做哪些业务，哪些接口已有实现 | [业务范围](business/01-业务范围.md) · [待确认事项](business/05-待确认事项.md) |
| 一笔订单或一次备货怎么走 | [业务流程与分批示例](business/02-业务流程.md) · [状态流转](business/03-状态流转.md) · [业务规则](business/04-业务规则.md) |
| 如何启动、验证和部署 | [后端 README](../README.md) · [开发协作与测试](development/collaboration.md) |
| 模块怎样协作，员工能操作哪些数据 | [架构图](architecture/商城开发架构.pdf) · [图源](architecture/商城开发架构.drawio) · [后台菜单与权限](architecture/后台菜单与权限.md) |
| 商品、订单、仓储的接口做到了哪一步 | [在售商品与促销](architecture/在售商品接口实现.md) · [小程序预结算与下单](architecture/小程序订单预结算与提交.md) · [后台订单查询与操作](architecture/后台订单查询.md) · [仓库与备货](architecture/仓库与备货.md) · [行政区划](architecture/行政区划.md) |
| 小程序前端页面开发与接口调用 | [小程序前端接入指南](architecture/小程序前端接入指南.md) · [Swagger UI 与 Knife4j](../README.md#在线接口文档) |
| 后端交易自测与跨模块联调核验 | [小程序交易联调清单](architecture/小程序交易联调清单.md) |
| 小程序登录、微信支付与退款如何配置 | [微信支付接入](architecture/微信支付接入.md) · [订单超时关单与会员账款](architecture/订单超时关单与会员账款.md) |
| 鹰眼查询与小程序设备续约 | [鹰眼设备只读查询](architecture/鹰眼设备只读查询.md) · [小程序鹰眼只读展示](architecture/小程序鹰眼只读展示.md) · [商城设备续约](architecture/商城设备续约.md) |
| 首页轮播、公告和热销如何配置和读取 | [首页 Banner](architecture/首页Banner.md) · [首页公告与热销](architecture/首页公告与热销.md) |
| 如何核对状态编码、展示名称和启停规则 | [业务字典](development/master-data-dictionaries.md) · [订单状态映射](business/03-状态流转.md#后台订单查询) |
| 如何设计接口、编写代码和变更库表 | [开发规范总览](development/README.md) · [API 与权限](development/api.md) · [Java 与 MyBatis](development/java.md) · [数据库规范](development/database.md) |
| 去哪里找表、字段和迁移记录 | [分域设计索引](database/00-overview.md) · [全库 DBML](database/mall-schema-full.dbml) · [Flyway 迁移](../mall-application/src/main/resources/db/migration/) |

## 核对版本

- 业务规则看确认记录。接口字段、路径和响应查对应版本生成的 OpenAPI。判断实现范围时，同时查看该分支的代码和测试。
- 库表设计图用于理解关系。核对目标版本的结构要从基线按顺序查看后续迁移。判断某个环境已执行到哪一步，需要该环境的迁移记录。
- 业务范围或状态改变时，在同一变更中更新相关章节、依据和待确认项。用 Git 历史追溯旧版，避免并列维护多份同名指南。

## 本地评审资料

有权使用内部资料的成员可将合辑、分析稿、评审清单放在仓库根目录的 `docs-local/`，保留文件日期。用浏览器打开目录中的离线索引或单份 HTML 文件即可查阅。

此目录不随 Git 分发，阅读本指南无需下载原件。切换到旧分支后，复制资料或构建镜像前应先检查 Git 与 Docker 的排除规则。
