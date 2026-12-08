-- SpotPointer: remove the legacy graph-based warehouse map (DESTRUCTIVE). The grid floorplan becomes the only map model.
--   * drops nav_edge (manual edges) and warehouse_map.background_image_url
--   * deletes graph-only maps (floor_tiles IS NULL) together with their nav_node beacons
--   * makes the floorplan columns of warehouse_map mandatory
-- Not touched: storage_place, stored_product, orders, placements, shipments, spot_task, floorplan_* tables and
-- the beacons of floorplan maps. SpotTasks reference storage places/warehouses only (no FK to maps or nodes);
-- active tasks in warehouses that lose their map are listed as NOTICEs and must be resolved separately.
-- Take a pg_dump backup first: deleted maps/beacons/edges can only be restored from it.
-- Deploy order: apply this script, then deploy the floorplan-only backend (the old backend maps the dropped column).
-- Rollback: db/rollback/U20261204_7__spotpointer_remove_legacy_graph.sql (structure only).

BEGIN;

DO $$
DECLARE
    r record;
BEGIN
    FOR r IN
        SELECT w.number AS warehouse_number, m.warehouse_map_id,
               (SELECT count(*) FROM nav_node n WHERE n.warehouse_map_id = m.warehouse_map_id) AS nodes,
               (SELECT count(*) FROM nav_edge e WHERE e.warehouse_map_id = m.warehouse_map_id) AS edges
        FROM warehouse_map m JOIN warehouse w ON w.warehouse_id = m.warehouse_id
        WHERE m.floor_tiles IS NULL
    LOOP
        RAISE NOTICE 'Removing legacy graph map % of warehouse % (% nodes, % edges)',
            r.warehouse_map_id, r.warehouse_number, r.nodes, r.edges;
    END LOOP;
    FOR r IN
        SELECT t.task_number, t.task_type, t.status, w.number AS warehouse_number
        FROM spot_task t
                 JOIN warehouse w ON w.warehouse_id = t.warehouse_id
                 JOIN warehouse_map m ON m.warehouse_id = t.warehouse_id
        WHERE m.floor_tiles IS NULL AND t.status IN ('PENDING', 'IN_PROGRESS')
        ORDER BY t.task_number
    LOOP
        RAISE NOTICE 'Active SpotTask % (% %) in warehouse % loses its map; it is kept unchanged',
            r.task_number, r.task_type, r.status, r.warehouse_number;
    END LOOP;
END $$;

DROP TABLE nav_edge;

DELETE FROM nav_node
WHERE warehouse_map_id IN (SELECT warehouse_map_id FROM warehouse_map WHERE floor_tiles IS NULL);

DELETE FROM warehouse_map WHERE floor_tiles IS NULL;

ALTER TABLE warehouse_map
    DROP COLUMN background_image_url,
    ALTER COLUMN floor_tiles SET NOT NULL,
    ALTER COLUMN floor_room_cells SET NOT NULL,
    ALTER COLUMN entrance_x SET NOT NULL,
    ALTER COLUMN entrance_y SET NOT NULL;

COMMIT;
