-- Run on the exact schema/data snapshot used by the matching benchmark run.
-- Save raw output, MySQL version, SHOW INDEX and table row counts with the report.

SELECT VERSION() AS mysql_version;
SHOW INDEX FROM foods;
SELECT COUNT(*) AS food_rows,
       SUM(status = 'ACTIVE') AS active_food_rows
FROM foods;

-- GET /api/foods, categoryId omitted. This models the JPA optional predicate.
EXPLAIN FORMAT=JSON
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.status = 'ACTIVE'
  AND (NULL IS NULL OR f.category_id = NULL)
ORDER BY f.id;

EXPLAIN ANALYZE
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.status = 'ACTIVE'
  AND (NULL IS NULL OR f.category_id = NULL)
ORDER BY f.id;

-- GET /api/foods?categoryId=1.
EXPLAIN FORMAT=JSON
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.status = 'ACTIVE'
  AND (1 IS NULL OR f.category_id = 1)
ORDER BY f.id;

EXPLAIN ANALYZE
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.status = 'ACTIVE'
  AND (1 IS NULL OR f.category_id = 1)
ORDER BY f.id;

-- GET /api/foods/1 uses JpaRepository.findById(id), then checks ACTIVE in Java.
EXPLAIN FORMAT=JSON
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.id = 1;

EXPLAIN ANALYZE
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.id = 1;

-- Search is included for a broader menu query review. The leading wildcard and
-- LOWER() can prevent ordinary B-tree use; actual choice must be verified.
EXPLAIN FORMAT=JSON
SELECT f.id, f.category_id, f.name, f.description, f.price,
       f.image_url, f.stock_quantity, f.status
FROM foods AS f
WHERE f.status = 'ACTIVE'
  AND (1 IS NULL OR f.category_id = 1)
  AND (LOWER(f.name) LIKE LOWER('%pho%') ESCAPE '!'
       OR LOWER(f.description) LIKE LOWER('%pho%') ESCAPE '!')
ORDER BY f.id;
