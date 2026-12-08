-- Rollback of SpotPointer MAP-1 (V20261204_6__spotpointer_floorplan.sql).
-- Redeploy the previous backend version first, then run this script.
-- Drops floorplan geometry (tiles, rooms, shelves, shelf slots, entrance). Nav nodes/edges, storage places
-- and SpotTasks are kept; TARGET nodes keep their last synchronised coordinates.

BEGIN;

DROP TABLE floorplan_shelf_slot;
DROP TABLE floorplan_shelf;
DROP TABLE floorplan_room;

ALTER TABLE warehouse_map
    DROP CONSTRAINT warehouse_map_floorplan_chk,
    DROP COLUMN entrance_y,
    DROP COLUMN entrance_x,
    DROP COLUMN floor_room_cells,
    DROP COLUMN floor_tiles;

COMMIT;
