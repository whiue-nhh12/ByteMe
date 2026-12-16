-- Apply ONCE to a dedicated, freshly seeded benchmark database only.
-- Creates 50 synthetic customers, carts and one-item carts for food id 1.
-- All accounts use the documented seed password ByteMeDemo!2026.
-- Dump the resulting database as the immutable fixture snapshot before each run.
SET time_zone = '+00:00';
START TRANSACTION;

UPDATE foods
SET status = 'ACTIVE', stock_quantity = 10
WHERE id = 1;

INSERT INTO users
    (id, full_name, email, phone, password_hash, role, status, created_at, updated_at)
WITH RECURSIVE sequence_numbers (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM sequence_numbers WHERE n < 50
)
SELECT
    900000 + n,
    CONCAT('Benchmark Customer ', LPAD(n, 2, '0')),
    CONCAT('bench_checkout_', LPAD(n, 2, '0'), '@byteme.example'),
    CONCAT('0919', LPAD(n, 6, '0')),
    '$2b$10$G62Lilvg88zuj9uaBhyVS.6353AW89LP/D3PEnYridbRObApk.MfW',
    'CUSTOMER', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM sequence_numbers;

INSERT INTO carts (id, user_id, created_at, updated_at)
WITH RECURSIVE sequence_numbers (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM sequence_numbers WHERE n < 50
)
SELECT 900000 + n, 900000 + n, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM sequence_numbers;

INSERT INTO cart_items (id, cart_id, food_id, quantity, created_at, updated_at)
WITH RECURSIVE sequence_numbers (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM sequence_numbers WHERE n < 50
)
SELECT 900000 + n, 900000 + n, 1, 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM sequence_numbers;

COMMIT;

SELECT COUNT(*) AS benchmark_customers
FROM users WHERE email LIKE 'bench_checkout_%@byteme.example';
SELECT COUNT(*) AS benchmark_carts
FROM carts WHERE user_id BETWEEN 900001 AND 900050;
SELECT COUNT(*) AS benchmark_cart_items
FROM cart_items WHERE cart_id BETWEEN 900001 AND 900050 AND food_id = 1 AND quantity = 1;
SELECT id, stock_quantity, status FROM foods WHERE id = 1;
