-- Run after one checkout benchmark against its dedicated, non-production DB.
-- Expected correctness case: 50 customers, stock=10, one item/customer.
SELECT COUNT(*) AS created_orders
FROM orders
WHERE user_id BETWEEN 900001 AND 900050;

SELECT COUNT(*) AS created_order_items,
       COALESCE(SUM(oi.quantity), 0) AS ordered_quantity
FROM order_items oi
JOIN orders o ON o.id = oi.order_id
WHERE o.user_id BETWEEN 900001 AND 900050;

SELECT id, stock_quantity AS final_stock, status
FROM foods WHERE id = 1;

SELECT COUNT(*) AS successful_customers_with_empty_carts
FROM carts c
WHERE c.user_id BETWEEN 900001 AND 900050
  AND EXISTS (SELECT 1 FROM orders o WHERE o.user_id = c.user_id)
  AND NOT EXISTS (SELECT 1 FROM cart_items ci WHERE ci.cart_id = c.id);

SELECT COUNT(*) AS rejected_customers_with_cart_item
FROM carts c
WHERE c.user_id BETWEEN 900001 AND 900050
  AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.user_id = c.user_id)
  AND EXISTS (SELECT 1 FROM cart_items ci WHERE ci.cart_id = c.id AND ci.food_id = 1 AND ci.quantity = 1);

SELECT COUNT(*) AS customers_with_duplicate_orders
FROM (
    SELECT user_id
    FROM orders
    WHERE user_id BETWEEN 900001 AND 900050
    GROUP BY user_id
    HAVING COUNT(*) > 1
) duplicates;

SELECT COUNT(*) AS orders_without_items
FROM orders o
WHERE o.user_id BETWEEN 900001 AND 900050
  AND NOT EXISTS (SELECT 1 FROM order_items oi WHERE oi.order_id = o.id);

SELECT COUNT(*) AS order_items_with_wrong_snapshot
FROM order_items oi
JOIN orders o ON o.id = oi.order_id
JOIN foods f ON f.id = oi.food_id
WHERE o.user_id BETWEEN 900001 AND 900050
  AND (oi.food_name <> f.name OR oi.unit_price <> f.price);
