-- Recompute derived lock quantities. The demo purge (V9_0_0) deleted dispense/return documents but
-- left the seeded locked_quantity values behind, so 26 of 27 drugs looked permanently reserved.
-- locked_quantity is derived state: only PREPARED dispense orders hold a lock.
UPDATE pharmacy_inventory_item inventory
SET locked_quantity = COALESCE((
        SELECT SUM(di.quantity)
        FROM dispense_item di
        JOIN dispense_order d ON d.id = di.dispense_order_id
        WHERE di.drug_id = inventory.drug_id
          AND d.status = 'PREPARED'
    ), 0),
    updated_at = NOW(),
    updated_by = 'system';
