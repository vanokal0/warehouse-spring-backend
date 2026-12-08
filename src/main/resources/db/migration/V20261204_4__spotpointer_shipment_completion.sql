-- SpotPointer BE-4B: shipment task completion (PostgreSQL). Additive: existing rows stay valid.
-- Apply BEFORE deploying the backend version with SHIPMENT completion (ddl-auto=validate).
-- Requires V20261204_3. Rollback: db/rollback/U20261204_4__spotpointer_shipment_completion.sql

BEGIN;

-- SpotPointer SHIPMENT tasks must know the exact pick location of their source stock. Tasks created before BE-4B
-- may lack it; they must be deleted (or given a storage place) before this script can be applied.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM spot_task WHERE task_type = 'SHIPMENT' AND storage_place_id IS NULL) THEN
        RAISE EXCEPTION 'spot_task has SHIPMENT tasks without storage_place_id; delete or fix them first';
    END IF;
END $$;

ALTER TABLE spot_task ADD CONSTRAINT spot_task_shipment_place_chk
    CHECK (task_type <> 'SHIPMENT' OR storage_place_id IS NOT NULL);

-- Shipment created on completion. SET NULL keeps the legacy shipment DELETE endpoint working.
ALTER TABLE spot_task ADD COLUMN product_shipment_id integer
    REFERENCES product_shipment (product_shipment_id) ON DELETE SET NULL;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_product_shipment_key UNIQUE (product_shipment_id);

ALTER TABLE spot_task DROP CONSTRAINT spot_task_completed_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_completed_chk CHECK (
    (status = 'COMPLETED') = (completed_at IS NOT NULL)
    AND (product_placement_id IS NULL OR task_type = 'PLACEMENT')
    AND (product_shipment_id IS NULL OR task_type = 'SHIPMENT')
    AND (status <> 'COMPLETED' OR (room_id IS NOT NULL AND storage_place_id IS NOT NULL)));

-- Shipped quantity per stock batch (on-hand = stored_product.product_quantity - shipments referencing it).
CREATE INDEX IF NOT EXISTS product_shipment_stored_product_idx ON product_shipment (stored_product_id);

COMMIT;
