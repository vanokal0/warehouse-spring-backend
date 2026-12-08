package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.GridCellDTO;
import com.vanokal0.warehouse_backend.dto.RouteDTO;
import com.vanokal0.warehouse_backend.dto.RouteDestinationDTO;
import com.vanokal0.warehouse_backend.dto.RouteNodeDTO;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import com.vanokal0.warehouse_backend.services.FloorplanRouter.Cell;
import com.vanokal0.warehouse_backend.services.NoRouteException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Mock indoor routing (no real positioning) on the grid floorplan: obstacle-aware pathfinding
 * ({@link FloorplanRouter}). Costs are grid steps in map units.
 */
@Service
public class WarehouseRouteService {
    // Label of the first path point of a route that starts at the warehouse entrance.
    static final String ENTRANCE = "ENTRANCE";
    static final String WAYPOINT = "WAYPOINT";

    private final WarehouseRepository warehouseRepository;
    private final WarehouseMapRepository warehouseMapRepository;
    private final NavNodeRepository navNodeRepository;
    private final FloorplanShelfRepository floorplanShelfRepository;
    private final FloorplanShelfSlotRepository floorplanShelfSlotRepository;

    @Autowired
    public WarehouseRouteService(WarehouseRepository warehouseRepository, WarehouseMapRepository warehouseMapRepository,
                                 NavNodeRepository navNodeRepository,
                                 FloorplanShelfRepository floorplanShelfRepository,
                                 FloorplanShelfSlotRepository floorplanShelfSlotRepository) {
        this.warehouseRepository = warehouseRepository;
        this.warehouseMapRepository = warehouseMapRepository;
        this.navNodeRepository = navNodeRepository;
        this.floorplanShelfRepository = floorplanShelfRepository;
        this.floorplanShelfSlotRepository = floorplanShelfSlotRepository;
    }

    /**
     * Grid route (4-directional, unit step cost) from the entrance — or the optional {@code from} beacon — to the
     * walkable cell next to the shelf slot of the TARGET's storage place. Beacons are only endpoints; walls, outside
     * cells and shelves are obstacles. Path points are cell centres at the start, every turn and the end.
     */
    @Transactional(readOnly = true)
    public RouteDTO findRoute(String warehouseNumber, String fromCode, String toCode) {
        String from = trimToNull(fromCode);
        String to = trimToNull(toCode);
        if (to == null) {
            throw new IllegalArgumentException("Query parameter 'to' (TARGET beacon code) is required; 'from' is"
                    + " optional (default: entrance).");
        }

        Warehouse warehouse = warehouseRepository.findByNumber(warehouseNumber)
                .filter(Warehouse::getIsActive)
                .orElseThrow(() -> new NoSuchElementException("Warehouse with number " + warehouseNumber + " not found"));
        WarehouseMap map = warehouseMapRepository.findByWarehouse(warehouse)
                .orElseThrow(() -> new NoSuchElementException(
                        "Floorplan for warehouse " + warehouseNumber + " is not configured."));

        Map<String, NavNode> nodesByCode = new HashMap<>();
        for (NavNode node : navNodeRepository.findByWarehouseMapOrderByIdAsc(map)) {
            nodesByCode.put(node.getCode(), node);
        }
        NavNode target = requireNode(nodesByCode, to, warehouseNumber);
        NavNode startNode = from == null ? null : requireNode(nodesByCode, from, warehouseNumber);
        if (target.getNodeType() != NavNodeType.TARGET) {
            throw new IllegalArgumentException("Node " + to + " is a " + target.getNodeType()
                    + " beacon; floorplan routes must end at a TARGET beacon linked to a storage place.");
        }
        String startCode = from == null ? ENTRANCE : from;

        StoragePlace place = target.getStoragePlace();
        if (place == null) {
            throw new NoRouteException("TARGET beacon " + to + " is not linked to a storage place.",
                    startCode, to, Reason.TARGET_NOT_LINKED, null);
        }
        FloorplanShelfSlot slot = findSlot(map, place).orElseThrow(() -> new NoRouteException(
                "Storage place " + place.getCode() + " of beacon " + to + " is not positioned on a shelf of the floorplan.",
                startCode, to, Reason.STORAGE_PLACE_NOT_ON_SHELF, place.getCode()));

        FloorplanRouter router = FloorplanRouter.of(FloorplanGrid.fromMap(map),
                floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map));
        List<Cell> goals = router.accessCells(slot.getX(), slot.getY());
        if (goals.isEmpty()) {
            throw new NoRouteException("Storage place " + place.getCode() + " at (" + slot.getX() + ", " + slot.getY()
                    + ") has no adjacent walkable cell free of shelves.",
                    startCode, to, Reason.DESTINATION_NOT_ACCESSIBLE, place.getCode());
        }

        List<Cell> starts = startCells(map, router, startNode);
        if (starts.isEmpty()) {
            String what = startNode == null ? "Warehouse entrance" : "Start beacon " + from;
            throw new NoRouteException(what + " is not on (or next to) a walkable cell free of shelves.",
                    startCode, to, Reason.INVALID_START, place.getCode());
        }

        List<Cell> cells = router.shortestPath(starts, goals);
        if (cells.isEmpty()) {
            throw new NoRouteException("No walkable route from " + startCode + " to storage place " + place.getCode()
                    + " (beacon " + to + "); walls or shelves block every access cell.",
                    startCode, to, Reason.UNREACHABLE, place.getCode());
        }

        String startType = startNode == null ? ENTRANCE : startNode.getNodeType().name();
        List<Integer> vertices = new ArrayList<>(FloorplanRouter.turningPoints(cells));
        if (vertices.size() == 1) {
            vertices.add(0);
        }
        List<RouteNodeDTO> path = new ArrayList<>(vertices.size());
        for (int k = 0; k < vertices.size(); k++) {
            int i = vertices.get(k);
            Cell cell = cells.get(i);
            boolean first = k == 0;
            boolean last = k == vertices.size() - 1;
            String code = first ? startCode : last ? to : "WP" + k;
            String type = first ? startType : last ? NavNodeType.TARGET.name() : WAYPOINT;
            path.add(new RouteNodeDTO(code, type, cell.x() + 0.5, cell.y() + 0.5, (double) i));
        }

        Cell access = cells.getLast();
        RouteDestinationDTO destination = new RouteDestinationDTO(to, place.getCode(), place.getRoom().getRoomNumber(),
                slot.getShelf().getCode(), slot.getShelfLevel(), new GridCellDTO(slot.getX(), slot.getY()),
                new GridCellDTO(access.x(), access.y()));
        return new RouteDTO(warehouseNumber, map.getVersion(), startCode, to, (double) (cells.size() - 1), path,
                RouteDTO.MODE_FLOORPLAN, destination);
    }

    // Entrance cell, the cell under a ROUTING beacon, or the access cells of a TARGET beacon's slot.
    private List<Cell> startCells(WarehouseMap map, FloorplanRouter router, NavNode startNode) {
        if (startNode == null) {
            Integer x = map.getEntranceX();
            Integer y = map.getEntranceY();
            return x != null && y != null && router.isPassable(x, y) ? List.of(new Cell(x, y)) : List.of();
        }
        if (startNode.getNodeType() == NavNodeType.TARGET) {
            return Optional.ofNullable(startNode.getStoragePlace())
                    .flatMap(place -> findSlot(map, place))
                    .map(slot -> router.accessCells(slot.getX(), slot.getY()))
                    .orElse(List.of());
        }
        int x = (int) Math.floor(startNode.getX());
        int y = (int) Math.floor(startNode.getY());
        return router.isPassable(x, y) ? List.of(new Cell(x, y)) : List.of();
    }

    private Optional<FloorplanShelfSlot> findSlot(WarehouseMap map, StoragePlace place) {
        return floorplanShelfSlotRepository.findByStoragePlace(place)
                .filter(slot -> Objects.equals(slot.getShelf().getWarehouseMap().getId(), map.getId()));
    }

    private static NavNode requireNode(Map<String, NavNode> nodesByCode, String code, String warehouseNumber) {
        NavNode node = nodesByCode.get(code);
        if (node == null) {
            throw new NoSuchElementException("Node " + code + " not found on the map of warehouse " + warehouseNumber + ".");
        }
        return node;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
