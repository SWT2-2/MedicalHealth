UPDATE pharmacy_return_record
SET status = 'FAILED'
WHERE status = 'RETURN_REQUESTED'
  AND refund_record_id IS NOT NULL
  AND completed_at IS NOT NULL;
