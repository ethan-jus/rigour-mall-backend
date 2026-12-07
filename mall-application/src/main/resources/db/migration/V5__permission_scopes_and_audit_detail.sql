ALTER TABLE iam_permission ADD COLUMN scope_kind ENUM('GLOBAL','PERSONAL','ORG','ASSIGNED') NOT NULL DEFAULT 'GLOBAL';
UPDATE iam_permission SET scope_kind='PERSONAL' WHERE code IN ('overview','password','password.change');
UPDATE iam_permission SET scope_kind='ORG' WHERE code IN ('accounts','logs','logs.export');
UPDATE iam_permission SET scope_kind='ASSIGNED'
WHERE code IN ('warehouses','warehouseDetail','accounts.create','accounts.edit','accounts.status','accounts.reset','accounts.delete');
ALTER TABLE iam_audit ADD COLUMN details TEXT;
