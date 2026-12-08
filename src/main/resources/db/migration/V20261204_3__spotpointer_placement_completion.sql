-- SpotPointer BE-4A: placement task completion (PostgreSQL). Additive: existing rows stay valid.
-- Apply BEFORE deploying the backend version with SpotTask completion (ddl-auto=validate).
-- Requires V20261204_2 (spot_task). Rollback: db/rollback/U20261204_3__spotpointer_placement_completion.sql

BEGIN;

-- PLACEMENT tasks belong to a warehouse; room and storage place are chosen during mobile execution.
ALTER TABLE spot_task ALTER COLUMN room_id DROP NOT NULL;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_room_chk CHECK (task_type = 'PLACEMENT' OR room_id IS NOT NULL);

ALTER TABLE spot_task ADD COLUMN completed_at timestamp with time zone;
-- Placement created on completion. SET NULL keeps the legacy placement DELETE endpoint working.
ALTER TABLE spot_task ADD COLUMN product_placement_id integer
    REFERENCES product_placement (product_placement_id) ON DELETE SET NULL;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_product_placement_key UNIQUE (product_placement_id);

ALTER TABLE spot_task DROP CONSTRAINT spot_task_status_check;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_status_check
    CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED'));

ALTER TABLE spot_task DROP CONSTRAINT spot_task_in_progress_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_in_progress_chk CHECK (
    status = 'PENDING' OR (assigned_employee_id IS NOT NULL AND started_at IS NOT NULL));

ALTER TABLE spot_task ADD CONSTRAINT spot_task_completed_chk CHECK (
    (status = 'COMPLETED') = (completed_at IS NOT NULL)
    AND (product_placement_id IS NULL OR task_type = 'PLACEMENT')
    AND (status <> 'COMPLETED' OR task_type <> 'PLACEMENT'
         OR (room_id IS NOT NULL AND storage_place_id IS NOT NULL)));

-- Exact storage location of a stock batch (NULL for legacy rows and legacy-created stock).
ALTER TABLE stored_product ADD COLUMN storage_place_id integer REFERENCES storage_place (storage_place_id);
CREATE INDEX stored_product_storage_place_idx ON stored_product (storage_place_id);

COMMIT;
