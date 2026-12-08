-- Rollback of V20261204_3 (SpotPointer BE-4A). Redeploy the BE-3 backend first, then run this script.
-- DESTRUCTIVE for task data the BE-3 schema cannot hold: COMPLETED tasks and PLACEMENT tasks without a room are
-- deleted. ProductPlacement/StoredProduct rows created by completion are kept; their storage place link is dropped.

BEGIN;

DROP INDEX IF EXISTS stored_product_storage_place_idx;
ALTER TABLE stored_product DROP COLUMN IF EXISTS storage_place_id;

DELETE FROM spot_task WHERE status = 'COMPLETED' OR room_id IS NULL;

ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_completed_chk;
ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_room_chk;
ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_in_progress_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_in_progress_chk CHECK (
    status <> 'IN_PROGRESS' OR (assigned_employee_id IS NOT NULL AND started_at IS NOT NULL));
ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_status_check;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_status_check CHECK (status IN ('PENDING', 'IN_PROGRESS'));

ALTER TABLE spot_task DROP COLUMN IF EXISTS product_placement_id;
ALTER TABLE spot_task DROP COLUMN IF EXISTS completed_at;
ALTER TABLE spot_task ALTER COLUMN room_id SET NOT NULL;

COMMIT;
