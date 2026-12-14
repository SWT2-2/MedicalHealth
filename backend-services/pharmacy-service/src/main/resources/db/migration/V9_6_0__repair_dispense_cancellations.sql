-- Rows created before the state column were pure cancellation tombstones (they have no dispense
-- order). Only those are marked CANCELLED; a LOCKED row that already owns an order came from a
-- normal paid flow and must stay active.
UPDATE prescription_dispense_cancellation c
SET state = 'CANCELLED'
WHERE c.state = 'LOCKED'
  AND NOT EXISTS (
        SELECT 1 FROM dispense_order d WHERE d.prescription_id = c.prescription_id
    );

-- Repair the old tombstone/paid race: a cancelled prescription must not keep an active dispense order.
UPDATE dispense_order d
JOIN prescription_dispense_cancellation c ON c.prescription_id = d.prescription_id
SET d.status = 'CANCELLED',
    d.version = COALESCE(d.version, 0) + 1,
    d.updated_at = NOW()
WHERE c.state = 'CANCELLED'
  AND d.status IN ('WAITING', 'PREPARING', 'PREPARED');

-- Recompute derived locks after cancelling the affected orders.
UPDATE pharmacy_inventory_item inventory
SET locked_quantity = COALESCE((
        SELECT SUM(di.quantity)
        FROM dispense_item di
        JOIN dispense_order d ON d.id = di.dispense_order_id
        WHERE di.drug_id = inventory.drug_id
          AND d.status = 'PREPARED'
    ), 0),
    version = COALESCE(inventory.version, 0) + 1,
    updated_at = NOW(),
    updated_by = 'system';
