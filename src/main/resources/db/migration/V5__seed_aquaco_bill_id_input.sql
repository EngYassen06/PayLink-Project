INSERT INTO service_input_field (
    service_id,
    field_key,
    label,
    data_type,
    is_required,
    validation_pattern,
    display_order,
    is_active
)
SELECT s.service_id, 'billId', 'Bill ID', 'TEXT', 1, NULL, 1, 1
FROM biller_service AS s
JOIN biller AS b ON b.biller_id = s.biller_id
WHERE b.code = 'AQUACO'
  AND s.code = 'WATER_BILL'
  AND NOT EXISTS (
      SELECT 1
      FROM service_input_field AS f
      WHERE f.service_id = s.service_id
        AND f.field_key = 'billId'
  );
