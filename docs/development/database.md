# 数据库与库表设计规范

本规范适用于 `rigour-mall-backend` 全部业务表的逻辑设计、物理 DDL 与 Flyway 数据库迁移脚本（目标引擎：MySQL 8.4 LTS，InnoDB，UTF8MB4）。

## 1. 命名与模块归属

### 1.1 表命名规则

- 全部使用小写 `snake_case`，单数名词。
- **全库业务表统一以所属模块前缀开头**，从表名即可判定写入归属：

| 模块 | 表前缀 | 写入职责 |
|---|---|---|
| `mall-identity` | `iam_*`（后台员工与权限）/ `identity_*`（商城会员） | 员工账号、角色、菜单、数据范围、审计；商城用户与微信绑定 |
| `mall-customer` | `customer_*` | 俱乐部档案、成员授权、地址簿、等级规则与变更 |
| `mall-catalog` | `catalog_*` | 品类、SPU/SKU 主档、属性、在售货架、促销与现金折扣规则 |
| `mall-supply` | `supply_*` | 供应商档案与供货行、仓库映射、备货、采购验收、库存、调拨、出库 |
| `mall-trade` | `trade_*` | 购物车、订单、报价版本、价格调整、地址快照、客户签收、订单状态日志 |
| `mall-credit` | `credit_*` | 账期档位配置、风控策略、授信额度台账 |
| `mall-contract` | `contract_*` | 合同模板版本、订单电子合同与签署证据 |
| `mall-finance` | `finance_*` | 支付流水、应收应付、收款核销、售后调账、发票申请与票据 |
| `mall-aftersale` | `aftersale_*` | 退换货申请、商品行、审核与质检事件、凭据 |
| `mall-support` | `support_*` | 客服工单、消息（区分公开回复与内部备注）、FAQ、客服接待设置 |
| `mall-operations` | `operations_*` | 首页 Banner/公告/热销配置版本、用户浏览事件、看板聚合读模型 |
| `mall-hawk` | `hawk_*` | 鹰眼设备映射、绑定关系、续约与设备报修记录 |

- 随着认证切换为 Redis Bearer Token，不再依赖 MySQL `SPRING_SESSION` 系列会话表（基线重整时一并移除）。
- **单写原则**：每张表只能由所属模块写入；其他模块不得直接写该表，读取需通过所属模块公开的 `api`（或经架构评审批准的只读读模型）。

### 1.2 字符集与存储引擎

- 强制指定 `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci`。
- 每张业务表和每个业务字段都必须附带简明中文 `COMMENT`。

## 2. 主键与字段类型规范

### 2.1 全库一刀切统一主键策略

- **全库所有表（包括重整后的 `iam_*` 与 `support_*`）统一使用 `BIGINT UNSIGNED NOT NULL PRIMARY KEY`**（雪花 ID / 有序分布式 ID 或自增 ID，统一由 `mall-foundation` 提供 ID 生成器或数据库自增策略，**严禁再引入 `CHAR(36)` UUID 主键**）：
  - 彻底消除 `CHAR(36)` 与 `BIGINT` 混合主键带来的类型割裂与关联复杂度；
  - 聚簇索引与二级索引体积更小、写入无随机页分裂；
  - 对外 JSON 契约一律序列化为 `String`（见 [HTTP API 规范](api.md)）。
- 纯多对多关联表（如 `iam_account_role`）可使用联合主键 `(account_id, role_id)`。

### 2.2 标准数据类型

| 业务含义 | 推荐类型 | 规范要求 |
|---|---|---|
| 内部主键 / 逻辑外键 / `created_by` | `BIGINT UNSIGNED` | 全库统一，彻底消除跨表 ID 类型转换 |
| 业务编码（订单号/SKU 码/供应商码） | `VARCHAR(32~64)` | 加唯一索引；误建逻辑删除后编码保留或按业务规则隔离 |
| 状态 / 类型枚举 | `VARCHAR(32)` | 存储英文 `UPPER_SNAKE_CASE` 枚举值（如 `ENABLED`、`PENDING_PAYMENT`），禁止魔法数字 `0/1/2` |
| 布尔标记 | `TINYINT(1)` / `BOOLEAN` | `NOT NULL DEFAULT 0` |
| 金额 | `DECIMAL(18, 2)` | 禁止使用 `FLOAT` / `DOUBLE`；如需分制（`BIGINT`）须全链路显式命名为 `*_cents` |
| 比例 / 折扣率 | `DECIMAL(10, 4)` | 如 `0.8000` 表示 8 折，注释写明取值范围 |
| 数量 | `INT` / `BIGINT` | 底层数量统一按最小计量单位（如“件”），箱规换算在明细或快照保留 |
| 日期 / 时间点 | `DATE` / `DATETIME(6)` | **统一存储 UTC 时间**，SQL 中使用 `CURRENT_TIMESTAMP(6)` 保持微秒精度一致；严禁使用 `TIMESTAMP` |
| 业务文件引用 | `JSON` | 在售、订单、合同、售后、财务的单份文件存一列 `{"file_key":"对象键","url":""}`。公桶可存稳定地址，私桶始终留空串，查询时重新签名。系统文件索引单独保存唯一对象键 |
| 扩展结构化快照 | `JSON` | 仅用于不可变快照或非高频筛选扩展属性，高频筛选字段必须抽为独立列 |

## 3. 公共字段规范

商城业务表统一包含以下六个公共字段，Flyway 的迁移元数据表按框架定义维护。

```sql
version     BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
created_by  BIGINT UNSIGNED NULL COMMENT '创建人员工ID，未知或无员工时为空',
created_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
updated_by  BIGINT UNSIGNED NULL COMMENT '更新人员工ID，未知或无员工时为空',
updated_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
deleted     TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除'
```

- 只追加的日志、事件和快照同样保留六字段。记录创建后保持固定版本，初始 `updated_at` 取插入时间，后续禁止更新该记录。
- 货架、图片、促销规则、促销明细、写入幂等记录和商品编号流水的旧同义列通过 `V202612151600` 原位更名并保留原值。`supply_stock_plan.revision` 与 `supply_stock_plan_review.revision` 分别表示备货提交轮次和对应审批轮次，公共并发版本使用各自的 `version`。
- 给存量表补时间时，仅根据已有创建、事件、处理或刷新时间回填可确认的数据。缺少时间依据的旧行保留 `NULL`。业务时间如 `occurred_at`、`processed_at` 仍作为独立事实使用。
- `deleted` 的字段存在性与删除能力分别由本节和第 5 节定义。

## 4. 外键与跨模块引用（架构红线）

- **严禁跨业务模块建物理外键（`FOREIGN KEY`）**。
  - 例如 `catalog_spu.supplier_code` 引用 `supply_supplier.supplier_code`，关联列使用普通联合索引 `idx_spu_supplier`，**不建数据库级 FK 约束**，有效性由 `mall-application` 编排调用 `mall-supply` API 校验。
- **模块内部父子表**（如 `supply_supplier` 与 `supply_supplier_contact`）可视需要建立物理外键或通过同一事务 + 应用层约束维护；不建物理 FK 时必须在列注释与索引中明确标注逻辑引用关系。

## 5. 删除与历史保留策略

每张表必须归入以下三类之一，并与接口 `DELETE` 行为对齐。只有允许逻辑删除的表才能通过业务操作更改 `deleted`。

| 策略 | 适用场景 | 规范要求 |
|---|---|---|
| **A. 禁止删除（仅状态停用/撤权）** | 已被交易、财务、合同、审计引用的主档与单据（用户、俱乐部、在售/已成交商品、订单、应收、发票、员工账号） | 不提供物理删除；通过 `status`（如 `DISABLED`/`CLOSED`/`REVOKED`）停用并保留历史追溯 |
| **B. 受控逻辑删除（`deleted` / `deleted_at`）** | 允许误建清理但需保留编码占用的档案（如无任何业务引用的供应商、品类、草稿商品） | 删除前服务层必须校验无下游引用；若存在唯一索引且允许重建同名记录，需设计归档/唯一键策略 |
| **C. 物理删除** | 仅限纯个人草稿、购物车行、收货地址簿（已下单地址已独立快照）等无历史追溯价值的数据 | 删除前校验归属权，不影响已生成业务单据 |

## 6. 索引与查询性能规范

- 索引命名规范：
  - 主键：`PRIMARY KEY (id)`；
  - 唯一索引：`uk_<表简名>_<字段>`；
  - 普通索引：`idx_<表简名>_<字段>`。
- 所有列表页的高频筛选条件、数据范围过滤列（如 `warehouse_id`、`club_id`、`owner_id`）及关联列必须评估联合索引，遵循最左前缀原则。
- 分页查询索引应尽量覆盖 `(筛选列..., 排序列, id)`，避免大表 `filesort`。
- **运营看板与数据中心（`mall-operations`）**：禁止在实时看板接口中对交易/履约/售后大表做无索引全表扫描或复杂多表 `GROUP BY`；高频汇总指标必须通过专用覆盖索引或异步/定时维护的统计读模型表承接。

## 7. Flyway 迁移规范

- 迁移脚本统一放在 `mall-application/src/main/resources/db/migration/`。
- 命名格式：`V<递增整数>__<模块或主题英文小写下划线>.sql`（双下划线，如 `V1__init_iam_and_support.sql`）。
- 合并 PR 前必须检查当前 `main` 分支最大版本号，避免冲突。
- **已上线或已在共享环境执行的迁移脚本严禁修改**（当前未上线前允许由架构负责人统一做一次基线重整，重整完成后即冻结历史版本）。
- **双实例滚动发布兼容**：生产环境执行 `api migrate` 后新旧两版应用会短暂共存。新增列优先允许为 `NULL` 或带默认值；删除/重命名列分两期发布完成。

### 在售、交易和财务的编号关联

在售、订单、财务及其单据之间，具备稳定唯一业务编号的关联只保存该编号。以供应商编码、商品编码、SKU 编码、在售编号、订单号、合同编号、收付款流水号和发票申请单号等为准。业务版本须带主单编号，禁止单独用版本号关联。内部自增或雪花 ID 继续承担行定位、鉴权和没有稳定编号时的引用。旧行在迁移时按原关联补齐编号，运行时禁止根据字段是否为空在编号与 ID 之间切换。主档编号禁止复用。订单号、在售编号、开票申请号、进项票号和销项票号分别在各自主表按单列唯一约束，不与删除标记、主键或供应商组成联合唯一键。明细表可以多行引用同一主单。业务单据不存页面按钮、统计、风险颜色等可推导值。需持久化的防重信息由技术记录承载。
