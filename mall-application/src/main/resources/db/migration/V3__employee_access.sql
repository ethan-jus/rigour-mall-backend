CREATE TABLE iam_unit (
    id VARCHAR(64) PRIMARY KEY, name VARCHAR(80) NOT NULL UNIQUE, kind ENUM('DEPARTMENT','WAREHOUSE') NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_role (
    code VARCHAR(64) PRIMARY KEY, name VARCHAR(80) NOT NULL UNIQUE, builtin BOOLEAN NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE, version BIGINT NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_account (
    id CHAR(36) PRIMARY KEY, username VARCHAR(80) NOT NULL UNIQUE, display_name VARCHAR(80) NOT NULL,
    phone VARCHAR(24) NOT NULL DEFAULT '', password_hash VARCHAR(255) NOT NULL, enabled BOOLEAN NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE, credential_version BIGINT NOT NULL DEFAULT 1, version BIGINT NOT NULL DEFAULT 1,
    failed_attempts INT NOT NULL DEFAULT 0, locked_until DATETIME(6), last_login DATETIME(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_account_role (
    account_id CHAR(36) NOT NULL, role_code VARCHAR(64) NOT NULL, PRIMARY KEY (account_id, role_code),
    FOREIGN KEY (account_id) REFERENCES iam_account(id), FOREIGN KEY (role_code) REFERENCES iam_role(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_account_unit (
    account_id CHAR(36) NOT NULL, unit_id VARCHAR(64) NOT NULL, PRIMARY KEY (account_id, unit_id),
    FOREIGN KEY (account_id) REFERENCES iam_account(id), FOREIGN KEY (unit_id) REFERENCES iam_unit(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_permission (
    code VARCHAR(80) PRIMARY KEY, name VARCHAR(80) NOT NULL, page_code VARCHAR(80),
    view_key VARCHAR(64), sort_order INT NOT NULL DEFAULT 0,
    FOREIGN KEY (page_code) REFERENCES iam_permission(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_menu (
    id VARCHAR(64) PRIMARY KEY, parent_id VARCHAR(64), title VARCHAR(80) NOT NULL, icon VARCHAR(32) NOT NULL DEFAULT '',
    permission_code VARCHAR(80), route_path VARCHAR(160) UNIQUE, sort_order INT NOT NULL, enabled BOOLEAN NOT NULL,
    source_type ENUM('STATIC','WAREHOUSES') NOT NULL DEFAULT 'STATIC', version BIGINT NOT NULL DEFAULT 1,
    FOREIGN KEY (parent_id) REFERENCES iam_menu(id), FOREIGN KEY (permission_code) REFERENCES iam_permission(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_role_grant (
    role_code VARCHAR(64) NOT NULL, permission_code VARCHAR(80) NOT NULL, data_scope ENUM('SELF','UNIT','ALL') NOT NULL,
    PRIMARY KEY (role_code,permission_code), FOREIGN KEY (role_code) REFERENCES iam_role(code),
    FOREIGN KEY (permission_code) REFERENCES iam_permission(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_audit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_id CHAR(36), actor_name VARCHAR(80) NOT NULL, roles VARCHAR(500) NOT NULL,
    area VARCHAR(48) NOT NULL, action_name VARCHAR(80) NOT NULL, target VARCHAR(180) NOT NULL, result ENUM('SUCCESS','FAILURE') NOT NULL,
    ip VARCHAR(64) NOT NULL, occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_iam_audit_actor (actor_id,id), INDEX ix_iam_audit_time (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE iam_audit_unit (
    audit_id BIGINT NOT NULL, unit_id VARCHAR(64) NOT NULL, PRIMARY KEY (audit_id,unit_id),
    FOREIGN KEY (audit_id) REFERENCES iam_audit(id), FOREIGN KEY (unit_id) REFERENCES iam_unit(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
