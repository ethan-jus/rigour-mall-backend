-- Each previously unimplemented page now has a dedicated Vue component with the same view key.
UPDATE iam_permission
SET view_key = CONCAT(UPPER(LEFT(code, 1)), SUBSTRING(code, 2))
WHERE page_code IS NULL AND view_key IS NULL
  AND code IN (
      'mallDataCenter', 'users', 'clubs', 'suppliers', 'categories', 'products',
      'stockPlans', 'arrivals', 'onSale', 'orders', 'receivables', 'payables',
      'invoicePending', 'invoiceDone', 'hawkUsers', 'hawkClubs', 'banners'
  );

-- V4 created these canonical entries at version 1. Keep administrator edits, aliases and group visibility.
UPDATE iam_menu AS menu
JOIN (
    VALUES
        ROW('overview', '01'),
        ROW('mallDataCenter', '01b'),
        ROW('users', '02'),
        ROW('customerService', '02b'),
        ROW('clubs', '03'),
        ROW('suppliers', '04'),
        ROW('categories', '05'),
        ROW('products', '06'),
        ROW('warehouses', '07'),
        ROW('stockPlans', '08'),
        ROW('arrivals', '09'),
        ROW('onSale', '10'),
        ROW('orders', '11'),
        ROW('receivables', '14'),
        ROW('payables', '15'),
        ROW('invoicePending', '16'),
        ROW('invoiceDone', '17'),
        ROW('hawkUsers', '18'),
        ROW('hawkClubs', '19'),
        ROW('banners', '21'),
        ROW('accounts', '24'),
        ROW('logs', '25'),
        ROW('password', '26')
) AS prototype(code, marker)
  ON menu.id = CONCAT('page-', prototype.code) AND menu.permission_code = prototype.code
SET menu.enabled = TRUE, menu.icon = prototype.marker, menu.version = menu.version + 1
WHERE menu.version = 1 AND menu.icon = '';
