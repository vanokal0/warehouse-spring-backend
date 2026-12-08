-- Rollback for V20261204_1__spotpointer_map_foundation.sql.
-- Deploy the previous backend version first; otherwise ddl-auto=validate fails on startup.
-- WARNING: deletes all warehouse maps, navigation nodes/edges and storage places.

BEGIN;

DROP TABLE IF EXISTS nav_edge;
DROP TABLE IF EXISTS nav_node;
DROP TABLE IF EXISTS storage_place;
DROP TABLE IF EXISTS warehouse_map;

COMMIT;
