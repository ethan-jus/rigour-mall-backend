# 01 · 系统管理、权限与审计域（`mall-identity` · `iam_*`）

覆盖管理后台 1207 原型「系统管理」全部能力（24 系统账号管理、25 系统操作记录、26 修改密码、角色与授权、菜单管理）以及全局员工认证（JSON 密码/短信登录 + Redis Bearer Token + 权限缓存）。

## 1. 重整要点（对比旧版 V3/V5 迁移）

1. **全表主键统一 `BIGINT UNSIGNED`**：消除旧版 `CHAR(36)` / `VARCHAR(64)` / `BIGINT` 三种主键混用的割裂。`code` 保留为业务唯一键（`UK`），关联关系全部使用紧凑 `BIGINT UNSIGNED`。
2. **去除 MySQL `ENUM`**：全部改为 `VARCHAR(32)` 存储 `UPPER_SNAKE_CASE` 枚举值，避免后续增减选项触发表重建。
3. **支持短信登录与 Redis Token 实时失效**：`iam_account.phone` 改为可空 `NULL` + 唯一索引；`credential_version` 控制会话失效，`iam_role.version` 联动 Redis 权限快照失效。
4. **移除 `SPRING_SESSION`**：后台会话由 Redis 托管，不再写入 MySQL。

## 2. 分域 ER 图（10 张表）

```mermaid
erDiagram
    iam_account ||--o{ iam_account_role : "拥有角色"
    iam_role ||--o{ iam_account_role : "分配给员工"
    iam_account ||--o{ iam_account_unit : "归属组织/仓库"
    iam_unit ||--o{ iam_account_unit : "包含员工"
    iam_role ||--o{ iam_role_grant : "授予权限"
    iam_permission ||--o{ iam_role_grant : "被授予"
    iam_permission ||--o{ iam_permission : "页面-按钮父子"
    iam_permission ||--o{ iam_menu : "绑定入口权限"
    iam_menu ||--o{ iam_menu : "目录-子菜单"
    iam_account ||--o{ iam_audit : "产生审计"
    iam_audit ||--o{ iam_audit_unit : "当时所属组织快照"
    iam_unit ||--o{ iam_audit_unit : "审计过滤单元"

    iam_account {
        bigint id PK
        varchar username UK
        varchar display_name
        varchar phone UK
        varchar password_hash
        varchar status
        bigint credential_version
        int failed_attempts
        datetime locked_until
        datetime last_login_at
        tinyint deleted
        bigint version
    }

    iam_unit {
        bigint id PK
        varchar code UK
        varchar name UK
        varchar kind
        tinyint enabled
        bigint version
    }

    iam_role {
        bigint id PK
        varchar code UK
        varchar name UK
        tinyint builtin
        tinyint enabled
        tinyint deleted
        bigint version
    }

    iam_permission {
        bigint id PK
        varchar code UK
        varchar name
        bigint parent_id FK
        varchar view_key
        varchar scope_kind
        int sort_order
    }

    iam_menu {
        bigint id PK
        bigint parent_id FK
        varchar title
        varchar icon
        bigint permission_id FK
        varchar route_path UK
        varchar source_type
        int sort_order
        tinyint enabled
        tinyint deleted
        bigint version
    }

    iam_role_grant {
        bigint role_id PK
        bigint permission_id PK
        varchar data_scope
    }

    iam_account_role {
        bigint account_id PK
        bigint role_id PK
    }

    iam_account_unit {
        bigint account_id PK
        bigint unit_id PK
    }

    iam_audit {
        bigint id PK
        bigint actor_id
        varchar actor_name
        varchar roles_snapshot
        varchar area
        varchar action_name
        varchar target
        varchar result
        varchar client_ip
        text details
        datetime occurred_at
    }

    iam_audit_unit {
        bigint audit_id PK
        bigint unit_id PK
    }
```

## 3. 核心表设计字典

### 3.1 `iam_account`（后台员工账号 · 策略 A/B：停用保留历史，误建可受控软删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK`，雪花/有序主键 |
| `username` | `VARCHAR(80)` | 是 | `UK (username)`，登录账号 |
| `display_name` | `VARCHAR(80)` | 是 | 员工姓名 |
| `phone` | `VARCHAR(24)` | 否 | `UK (phone)`，可空；非空时唯一，支持短信验证码登录 |
| `password_hash` | `VARCHAR(255)` | 是 | BCrypt 密码摘要 |
| `status` | `VARCHAR(32)` | 是 | `ENABLED` / `DISABLED` |
| `credential_version` | `BIGINT UNSIGNED` | 是 | 默认 `1`；改密/重置密码/停用/软删递增，触发 Redis Token 立即失效 |
| `failed_attempts` | `INT` | 是 | 默认 `0`，连续登录失败次数 |
| `locked_until` | `DATETIME(6)` | 否 | 账号锁定截止时间（UTC） |
| `last_login_at` | `DATETIME(6)` | 否 | 最后登录时间（UTC） |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0`；软删后保留历史审计关联 |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_iam_account_username (username)`、`uk_iam_account_phone (phone)`、`idx_iam_account_status (deleted, status, id)`。

### 3.2 `iam_unit`（组织与仓库授权单元 · 策略 A：禁删仅停用）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK`；`supply_warehouse.iam_unit_id` 逻辑引用此 ID |
| `code` | `VARCHAR(64)` | 是 | `UK (code)`，稳定编码（如 `DEPT_SALES`、`WH_HQ`） |
| `name` | `VARCHAR(80)` | 是 | `UK (name)`，部门或仓库名称 |
| `kind` | `VARCHAR(32)` | 是 | `DEPARTMENT`（部门）/ `WAREHOUSE`（仓库） |
| `enabled` | `TINYINT(1)` | 是 | 默认 `1` |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

### 3.3 `iam_role`（角色定义 · 策略 B：内置禁删，自定义无引用可软删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `code` | `VARCHAR(64)` | 是 | `UK (code)`；6 内置角色：`SUPER_ADMIN`/`OPERATIONS`/`FINANCE`/`WAREHOUSE`/`SALES`/`CUSTOMER_SERVICE` |
| `name` | `VARCHAR(80)` | 是 | `UK (name)`，角色显示名 |
| `builtin` | `TINYINT(1)` | 是 | `1` 为内置角色（禁止删改编码与停用） |
| `enabled` | `TINYINT(1)` | 是 | 默认 `1` |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0` |
| 公共列 | — | 是 | `version`（授权变更时递增，驱动 Redis 权限快照刷新）、审计时间列 |

### 3.4 `iam_permission` & `iam_role_grant` & `iam_menu`

- **`iam_permission`**（策略 A）：`id` (`PK`)、`code` (`UK`, 如 `accounts`、`accounts.export`)、`name`、`parent_id`（按钮指向所属页面 `id`）、`view_key`（前端组件映射标识）、`scope_kind`（`GLOBAL` / `PERSONAL` / `ORG` / `ASSIGNED`）、`sort_order`。
- **`iam_role_grant`**（策略 C）：联合主键 `(role_id, permission_id)` + `data_scope`（`SELF` / `UNIT` / `ALL`）；要求按钮授权的数据范围不得大于所属页面授权范围。
- **`iam_menu`**（策略 B）：`id` (`PK`)、`parent_id`、`title`、`icon`、`permission_id`、`route_path` (`UK`)、`source_type`（`STATIC` / `WAREHOUSES`）、`sort_order`、`enabled`、`deleted` + 公共列。

### 3.5 `iam_audit` & `iam_audit_unit`（只追加审计 · 策略 A：严禁删除/修改）

- **`iam_audit`**：`id` (`PK`)、`actor_id` (`BIGINT UNSIGNED`, 可空如登录失败未匹配账号)、`actor_name`、`roles_snapshot` (`VARCHAR(500)`)、`area` (`VARCHAR(48)`)、`action_name` (`VARCHAR(80)`)、`target` (`VARCHAR(180)`)、`result` (`SUCCESS` / `FAILURE`)、`client_ip` (`VARCHAR(64)`)、`details` (`TEXT`，脱敏后 JSON/文本，严禁落密码与 Token)、`occurred_at` (`DATETIME(6)` UTC)。
  - 索引：`idx_iam_audit_time (occurred_at, id)`、`idx_iam_audit_actor (actor_id, occurred_at, id)`、`idx_iam_audit_area (area, occurred_at, id)`。
- **`iam_audit_unit`**：联合主键 `(audit_id, unit_id)`，记录操作发生时员工归属的部门/仓库快照，索引 `idx_iam_audit_unit_unit (unit_id, audit_id)` 支撑按组织范围高效分页过滤。
