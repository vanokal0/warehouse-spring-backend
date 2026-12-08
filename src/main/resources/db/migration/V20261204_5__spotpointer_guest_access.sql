-- SpotPointer BE-5: guest (QR) task access (PostgreSQL). Additive: existing rows stay valid.
-- Apply BEFORE deploying the backend version with guest access (ddl-auto=validate).
-- Requires V20261204_4. Rollback: db/rollback/U20261204_5__spotpointer_guest_access.sql

BEGIN;

-- One active guest delegation per task. Only the SHA-256 hash of the access token is stored; re-issuing replaces it.
-- guest_delegated_by_employee_id is the responsible WMS employee (also recorded on the created placement/shipment).
ALTER TABLE spot_task ADD COLUMN guest_name varchar(100);
ALTER TABLE spot_task ADD COLUMN guest_delegated_by_employee_id integer REFERENCES employee (employee_id);
ALTER TABLE spot_task ADD COLUMN guest_delegated_at timestamp with time zone;
ALTER TABLE spot_task ADD COLUMN guest_token_hash varchar(64);
ALTER TABLE spot_task ADD COLUMN guest_token_expires_at timestamp with time zone;
-- Set when the token is invalidated (task completed by the guest).
ALTER TABLE spot_task ADD COLUMN guest_token_revoked_at timestamp with time zone;

ALTER TABLE spot_task ADD CONSTRAINT spot_task_guest_token_hash_key UNIQUE (guest_token_hash);

ALTER TABLE spot_task ADD CONSTRAINT spot_task_guest_chk CHECK (
    (guest_name IS NULL AND guest_delegated_by_employee_id IS NULL AND guest_delegated_at IS NULL
        AND guest_token_hash IS NULL AND guest_token_expires_at IS NULL AND guest_token_revoked_at IS NULL)
    OR (guest_name IS NOT NULL AND guest_delegated_by_employee_id IS NOT NULL AND guest_delegated_at IS NOT NULL
        AND guest_token_hash IS NOT NULL AND guest_token_expires_at IS NOT NULL
        -- a delegated task is executed by the guest, never by an employee
        AND assigned_employee_id IS NULL));

-- Started/completed tasks are owned by an employee or by the delegated guest.
ALTER TABLE spot_task DROP CONSTRAINT spot_task_in_progress_chk;
ALTER TABLE spot_task ADD CONSTRAINT spot_task_in_progress_chk CHECK (
    status = 'PENDING'
    OR ((assigned_employee_id IS NOT NULL OR guest_name IS NOT NULL) AND started_at IS NOT NULL));

COMMIT;
