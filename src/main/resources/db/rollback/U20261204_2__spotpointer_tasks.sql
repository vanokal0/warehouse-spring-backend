-- Rollback for V20261204_2__spotpointer_tasks.sql.
-- Deploy the previous backend version first; otherwise ddl-auto=validate fails on startup.
-- WARNING: deletes all SpotPointer tasks. Legacy WMS tables are not touched.

BEGIN;

DROP TABLE IF EXISTS spot_task;

COMMIT;
