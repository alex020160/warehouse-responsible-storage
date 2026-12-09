-- Read-only verification queries; run after seed or application operations.
SELECT delivery_id, status, expected_date, actual_date FROM delivery ORDER BY sort_order;
SELECT delivery_id, product_id, expected_quantity, actual_quantity FROM delivery_item ORDER BY sort_order;
SELECT discrepancy_id, delivery_item_id, discrepancy_type, quantity_difference FROM discrepancy_state ORDER BY sort_order;
SELECT cell_id, capacity, available_capacity, status FROM storage_cell_state ORDER BY sort_order;
SELECT b.batch_id, i.product_id, b.quantity AS accepted, COALESCE(SUM(p.quantity),0) AS placed
FROM batch b JOIN delivery_item i USING(delivery_item_id) LEFT JOIN placement p USING(batch_id)
GROUP BY b.batch_id, i.product_id ORDER BY b.batch_id;
SELECT placement_id, batch_id, cell_id, quantity, placement_date FROM placement ORDER BY sort_order;
-- Eight base tables; two views. A zero result confirms the capacity invariant.
SELECT count(*) AS negative_free_capacity FROM storage_cell_state WHERE available_capacity<0;
SELECT table_name, column_name, data_type, is_nullable FROM information_schema.columns
WHERE table_schema='public' ORDER BY table_name, ordinal_position;
