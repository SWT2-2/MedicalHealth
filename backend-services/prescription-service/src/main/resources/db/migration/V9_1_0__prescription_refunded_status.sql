UPDATE prescription p
JOIN prescription_payment_read_model ppm ON ppm.prescription_id = p.id
SET p.status = 'REFUNDED'
WHERE ppm.refund_status = 'REFUNDED';
