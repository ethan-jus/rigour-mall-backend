# Java 与 MyBatis 开发规范

本规范适用于 `rigour-mall-backend` 的 Java 代码、MyBatis Mapper XML 和测试代码。分支与 PR 流程见 [CONTRIBUTING.md](../../CONTRIBUTING.md)，接口与库表契约见 [HTTP API 规范](api.md) 与 [数据库设计规范](database.md)。

## 1. 改动范围与评审原则

- 一个 PR 聚焦一个可评审任务；无关格式化、依赖升级与独立重构单独提 PR。
- 修复缺陷先建立可复现用例；涉及接口、权限、数据或发布行为改动时，先核对调用方与契约。
- 优先保证行为正确性、权限与数据范围边界、事务与并发安全、模块边界及可验证性。

## 2. Java 代码风格与注释

- 遵循根目录 `.editorconfig`：UTF-8、LF 换行、**4 空格缩进**。
- 命名：类/接口/枚举用 `UpperCamelCase`，方法/变量用 `lowerCamelCase`，常量用 `UPPER_SNAKE_CASE`。
- **禁止通配符导入（`*`）**，统一显式导入。
- 每行最多一条语句；`if`/`else`/`for`/`while`/`try`/`catch` 一律使用花括号且块内语句另起行。
- 过长参数列表与链式调用按逻辑换行，复杂步骤提取为语义清晰的私有方法。
- **必须加注释的场景**：隐含业务约束、权限与数据范围边界、事务边界、乐观锁/并发控制、兼容性分支与防重逻辑，注释须写清**原因和约束**。公开 `api` 接口方法用 Javadoc 说明前置条件、返回值和失败语义。

## 3. 模块化单体边界与 `mall-application` 分包（ArchUnit 强校验）

- **业务模块封装**：
  - 跨模块可调用的接口、请求/结果 Record 和领域异常放在 `com.rigour.mall.<module>.api`；
  - Mapper、表映射实体、SQL XML 与实现类放在 `com.rigour.mall.<module>.internal`，禁止外部模块引用；
  - 业务模块之间**不允许直接声明 Maven 依赖**，跨域协作由 `mall-application` 调用各模块 `api` 编排。
- **`mall-application` 强制按域分包（防止大泥球与 Git 冲突）**：
  - `com.rigour.mall.config`：安全多链、全局异常、Jackson（`Long -> String`）、Redis、OpenAPI 等公共配置；
  - `com.rigour.mall.web.admin.<domain>`：管理端按业务域拆分的 Controller 与请求/响应 DTO；
  - `com.rigour.mall.web.mini.<domain>`：小程序端按业务域拆分的 Controller 与 DTO；
  - `com.rigour.mall.web.callback.<channel>`：第三方回调入口；
  - `com.rigour.mall.usecase.<domain>`：跨模块事务与流程编排服务；
  - `com.rigour.mall.integration.<channel>`：外部渠道轻封装客户端。
- **共享技术组件**：无业务语义的通用分页 DTO、统一错误码与业务异常基类、ID 生成器、时间工具等放在 `mall-foundation`。
- **导入导出复用**。用字段定义封装表头、校验和取值。流程一致的全局主档继承 `MasterWorkbookController`，通过多态实现字段映射、分页查询和新增操作。仅导出或数据范围不同的业务组合使用公共列和文件工具，保留各自的权限检查。避免按模块名集中编写分支。见[接入指南](import-export.md)。

## 4. MyBatis 与 SQL 规范

项目使用 MyBatis-Plus 3.5.19，采用 **「简单按主键 CRUD 可用 `BaseMapper`，其余全部收口到 Mapper XML」** 的边界：

- **允许使用 `BaseMapper` 的场景**：仅限单表按主键查询（`selectById`）、单表插入（`insert`）和无并发/权限风险的极简单表操作。
- **强制写入 Mapper XML（`src/main/resources/mapper/XxxMapper.xml`）的场景**：
  - 所有分页列表查询与总数统计（必须用 `<sql>` / `<include>` 复用同一业务过滤与数据权限条件）；
  - 所有动态多条件筛选、排序（动态排序用 `<choose>` 白名单映射，严禁 `${...}` 直接拼接用户输入）；
  - 所有联表查询与聚合统计；
  - 所有带乐观锁 `version`、状态前置条件或权限范围约束的 `UPDATE` / `DELETE`。
- **明确禁止**：
  - 禁止使用 `QueryWrapper` / `LambdaQueryWrapper` / `UpdateWrapper` 拼接业务条件；
  - 禁止使用 `@Select` / `@Update` / `@Delete` / `@Insert` SQL 注解或 SQL Provider；
  - 禁止在 Java 字符串中拼接 SQL 或 `<script>` 片段；
  - 禁止引入 JPA 实体注解（`@Entity`/`@Table` 等）与 MyBatis 混用。
- **SQL 编写风格**：关键字大写、主要子句分行、禁止 `SELECT *`；分页必须指定确定排序（末位加唯一主键如 `id DESC`）；更新和删除后校验受影响行数。

## 5. 事务、并发、导出与外部集成红线

- **事务边界**：同库多步写入（如单据 + 明细 + 状态日志 + 审计）在同一 `@Transactional` 边界内提交；外部 HTTP 调用（支付、短信、签约、物流、鹰眼）**禁止放在数据库事务内执行**，须事务提交后再外呼并以业务号保证幂等。
- **导出禁止大事务**：CSV/Excel 流式导出**严禁在 Controller 或循环查询写出响应流的方法上标注 `@Transactional`**，防止慢客户端长期占用数据库连接打满连接池；导出审计日志在导出结束后单独写入。
- **金额计算**：全程使用 `BigDecimal` 并显式声明 `RoundingMode` 与精度，禁止 `double`/`float`。
- **并发更新**：涉及多人协作修改的主档与状态单据，采用乐观锁 `version` 或行级锁，冲突时抛出标准业务异常并映射为 HTTP `409`（`VERSION_CONFLICT` / `STATE_CONFLICT`）。
- **外部渠道 SDK 接入红线（Java 25 + Spring Boot 4.2 兼容性保护）**：
  - 对接微信支付、短信、电子签章、对象存储、物流、鹰眼等外部系统时，**禁止随意引入绑定 Spring Boot 2/3、旧版 Jackson 2 或 `javax.*` 的重型第三方 Starter**；
  - 优先采用 **JDK 原生 `java.net.http.HttpClient` + 官方标准 REST API** 在 `mall-application` 的 `integration.<channel>` 包内做轻量封装；
  - 确需引入官方 Java SDK 时，必须先在当前 Java 25 + Spring Boot 4.2 环境下通过独立编译与单元测试，并经架构负责人审批后方可加入 `pom.xml`。

## 6. 测试与验证规范

- 测试必须包含有效断言，且可独立、重复运行，不依赖本机手工数据。
- 纯业务规则优先写快速单元测试；涉及 Mapper XML SQL、事务回滚、权限过滤与 HTTP 契约的改动必须编写集成测试（基于 Testcontainers MySQL/Redis）。
- 修复缺陷时必须补充能复现原问题并防止回归的测试用例。
- 完整验证命令（须运行 Docker）：
  - macOS / Linux：`./mvnw -B -ntp verify`
  - Windows PowerShell：`.\mvnw.cmd -B -ntp verify`
- PR 中须如实填写实际运行的验证命令与结果、未覆盖范围，以及接口/数据库/发布影响。
