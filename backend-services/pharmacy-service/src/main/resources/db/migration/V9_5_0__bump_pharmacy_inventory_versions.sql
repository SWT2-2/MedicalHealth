-- Invalidate optimistic-lock versions cached by old instances after the lock recomputation, so a
-- stale instance cannot write back a pre-migration locked_quantity. Deployments must still avoid
-- running PREPARE concurrently with the recomputation (rolling upgrade: stop old instances first).
UPDATE pharmacy_inventory_item
SET version = COALESCE(version, 0) + 1,
    updated_at = NOW(),
    updated_by = 'system';
