-- Representative SQL translated from OrderRepository.search/countMatching.
-- Capture this output on the exact milestone schema/data and compare it with
-- the MySQL statement captured from Hibernate logs when available.
SELECT VERSION() AS mysql_version;
SHOW INDEX FROM orders;
SELECT COUNT(*) AS order_rows FROM orders;

-- Employee queue: no owner/type filter, four non-terminal statuses, page 0/20.
EXPLAIN FORMAT=JSON
SELECT o.*
FROM orders AS o
WHERE (NULL IS NULL OR o.user_id = NULL)
  AND (NULL IS NULL OR o.order_type = NULL)
  AND o.status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPING')
ORDER BY o.created_at DESC, o.id DESC
LIMIT 20 OFFSET 0;

EXPLAIN ANALYZE
SELECT o.*
FROM orders AS o
WHERE (NULL IS NULL OR o.user_id = NULL)
  AND (NULL IS NULL OR o.order_type = NULL)
  AND o.status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPING')
ORDER BY o.created_at DESC, o.id DESC
LIMIT 20 OFFSET 0;

-- Customer view: owner filter, all statuses, optional order type omitted.
EXPLAIN FORMAT=JSON
SELECT o.*
FROM orders AS o
WHERE (4 IS NULL OR o.user_id = 4)
  AND (NULL IS NULL OR o.order_type = NULL)
  AND o.status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPING', 'COMPLETED', 'CANCELLED')
ORDER BY o.created_at DESC, o.id DESC
LIMIT 20 OFFSET 0;

EXPLAIN ANALYZE
SELECT o.*
FROM orders AS o
WHERE (4 IS NULL OR o.user_id = 4)
  AND (NULL IS NULL OR o.order_type = NULL)
  AND o.status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPING', 'COMPLETED', 'CANCELLED')
ORDER BY o.created_at DESC, o.id DESC
LIMIT 20 OFFSET 0;
