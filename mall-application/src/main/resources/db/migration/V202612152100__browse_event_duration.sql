ALTER TABLE operations_user_browse_event
    ADD COLUMN duration_seconds MEDIUMINT UNSIGNED NULL COMMENT '本次前台停留秒数，未采集为空';
