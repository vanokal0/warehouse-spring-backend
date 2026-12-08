-- Rollback of V20261204_5 (SpotPointer BE-5). Redeploy the BE-4B backend first, then run this script.
-- Guest-executed COMPLETED tasks are kept and attributed to the delegating employee (their placement/shipment rows
-- already reference that employee). Guest delegations of PENDING tasks are dropped (tasks return to the pool).
-- Fails if a guest task is IN_PROGRESS: complete it first.

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM spot_task WHERE status = 'IN_PROGRESS' AND guest_name IS NOT NULL) THEN
        RAISE EXCEPTION 'spot_task has IN_PROGRESS guest tasks; complete them before rolling back';
    END IF;
END $$;

ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_guest_chk;

UPDATE spot_task SET assigned_employee_id = guest_delegated_by_employee_id
WHERE status = 'COMPLETED' AND assigned_employee_id IS NULL AND guest_name IS NOT NULL;

ALTER TABLE spot_task DROP CONSTRAINT IF EXISTS spot_task_in_progress_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_in_progress_chk CHECK (
    status = 'PENDING' OR (assigned_employee_id IS NOT NULL AND started_at IS NOT NULL));

ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_token_revoked_at;
ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_token_expires_at;
ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_token_hash;
ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_delegated_at;
ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_delegated_by_employee_id;
ALTER TABLE spot_task DROP COLUMN IF EXISTS guest_name;

COMMIT;
