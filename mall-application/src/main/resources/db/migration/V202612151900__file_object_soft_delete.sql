-- 部分环境已由全库审计字段迁移添加 deleted。全新库也需保留已删除文件的归属和摘要。
SET @file_delete_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'sys_file_object' AND column_name = 'deleted'),
    'SELECT 1',
    'ALTER TABLE sys_file_object ADD COLUMN deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''逻辑删除标记(1已删/0未删)'''
);
PREPARE file_delete_stmt FROM @file_delete_ddl;
EXECUTE file_delete_stmt;
DEALLOCATE PREPARE file_delete_stmt;
