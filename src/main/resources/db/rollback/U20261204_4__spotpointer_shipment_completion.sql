-- Rollback of V20261204_4 (SpotPointer BE-4B). Redeploy the BE-4A backend first, then run this script.
-- Non-destructive: completed SHIPMENT tasks are kept (BE-4A schema allows them); only their shipment link is dropped.
-- ProductShipment rows created by completion are kept.

BEGIN;

DROP INDEX IF EXISTS product_shipment_stored_product_idx;

ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_completed_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_completed_chk CHECK (
    (status = 'COMPLETED') = (completed_at IS NOT NULL)
    AND (product_placement_id IS NULL OR task_type = 'PLACEMENT')
    AND (status <> 'COMPLETED' OR task_type <> 'PLACEMENT'
         OR (room_id IS NOT NULL AND storage_place_id IS NOT NULL)));

ALTER TABLE spot_task DROP COLUMN IF EXISTS product_shipment_id;
ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_shipment_place_chk;

COMMIT;
