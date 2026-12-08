package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.RouteDTO;
import com.vanokal0.warehouse_backend.dto.RouteNodeDTO;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import com.vanokal0.warehouse_backend.services.NoRouteException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static com.vanokal0.warehouse_backend.TestFixtures.room;
import static com.vanokal0.warehouse_backend.TestFixtures.storagePlace;
import static com.vanokal0.warehouse_backend.TestFixtures.warehouse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WarehouseRouteServiceTest {

    @Mock
    private WarehouseRepository warehouseRepository;
    @Mock
    private WarehouseMapRepository warehouseMapRepository;
    @Mock
    private NavNodeRepository navNodeRepository;
    @Mock
    private FloorplanShelfRepository floorplanShelfRepository;
    @Mock
    private FloorplanShelfSlotRepository floorplanShelfSlotRepository;

    private WarehouseRouteService service;
    private WarehouseMap map;
    private final List<NavNode> nodes = new ArrayList<>();
    private final List<FloorplanShelf> shelves = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new WarehouseRouteService(warehouseRepository, warehouseMapRepository, navNodeRepository,
                floorplanShelfRepository, floorplanShelfSlotRepository);
        Warehouse warehouse = warehouse(1, "MA1", "Addr", true);
        map = new WarehouseMap();
        map.setId(5);
        map.setWarehouse(warehouse);
        map.setVersion(3);
        lenient().when(warehouseRepository.findByNumber("MA1")).thenReturn(Optional.of(warehouse));
        lenient().when(warehouseMapRepository.findByWarehouse(warehouse)).thenReturn(Optional.of(map));
        lenient().when(navNodeRepository.findByWarehouseMapOrderByIdAsc(map)).thenReturn(nodes);
    }

    private NavNode node(String code, NavNodeType type, double x, double y) {
        NavNode node = new NavNode();
        node.setId(nodes.size() + 1);
        node.setWarehouseMap(map);
        node.setCode(code);
        node.setNodeType(type);
        node.setX(x);
        node.setY(y);
        nodes.add(node);
        return node;
    }

    private static List<String> codes(RouteDTO route) {
        return route.getPath().stream().map(RouteNodeDTO::getCode).toList();
    }

    @Test
    void unknownNode_throwsNotFound() {
        node("R1", NavNodeType.ROUTING, 0, 0);

        assertThatThrownBy(() -> service.findRoute("MA1", "R1", "X9"))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("X9");
    }

    @Test
    void nodeCodesAreCaseSensitive() {
        node("T1", NavNodeType.TARGET, 0, 0);

        assertThatThrownBy(() -> service.findRoute("MA1", "t1", "T1"))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void missingTarget_throwsBadRequest_beforeAnyLookup() {
        assertThatThrownBy(() -> service.findRoute("MA1", "R1", "  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.findRoute("MA1", null, null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(warehouseRepository);
    }

    // --- Floorplan -------------------------------------------------------------------------------------------------

    /*
     * x: 012345678
     * 0  WWWWWWWWW
     * 1  WFFFFFFFW   shelf S1 x1..3 (slot P1 at (1,1)); shelf S4 x5..7 y1..2 (enclosed slot P4 at (6,1))
     * 2  WFFFFFFFW
     * 3  WIIDIIIIW   door (3,3)
     * 4  WCCCCCCCD   corridor, entrance door (8,4)
     * 5  WIIIIIIIW
     * 6  WFFFFFFFW   closed room (no door): shelf S3 at (1,6), slot P3
     * 7  WWWWWWWWW
     */
    private void floorplan() {
        map.setWidth(9.0);
        map.setHeight(8.0);
        map.setFloorTiles(String.join("\n",
                "WWWWWWWWW",
                "WFFFFFFFW",
                "WFFFFFFFW",
                "WIIDIIIIW",
                "WCCCCCCCD",
                "WIIIIIIIW",
                "WFFFFFFFW",
                "WWWWWWWWW"));
        map.setEntranceX(8);
        map.setEntranceY(4);
        lenient().when(floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map)).thenReturn(shelves);
        lenient().when(floorplanShelfSlotRepository.findByStoragePlace(any())).thenReturn(Optional.empty());
    }

    private FloorplanShelf shelf(String code, int x, int y, int width, int height) {
        FloorplanShelf shelf = new FloorplanShelf();
        shelf.setId(shelves.size() + 1);
        shelf.setWarehouseMap(map);
        shelf.setCode(code);
        shelf.setX(x);
        shelf.setY(y);
        shelf.setWidth(width);
        shelf.setHeight(height);
        shelves.add(shelf);
        return shelf;
    }

    private NavNode target(String code, String placeCode, FloorplanShelf shelf, int x, int y) {
        StoragePlace place = storagePlace(nodes.size() + 100, placeCode,
                room(7, "MA1-1", map.getWarehouse(), true), true);
        NavNode node = node(code, NavNodeType.TARGET, x + 0.5, y + 0.5);
        node.setStoragePlace(place);
        if (shelf != null) {
            FloorplanShelfSlot slot = new FloorplanShelfSlot();
            slot.setShelf(shelf);
            slot.setStoragePlace(place);
            slot.setX(x);
            slot.setY(y);
            slot.setShelfLevel(2);
            lenient().when(floorplanShelfSlotRepository.findByStoragePlace(place)).thenReturn(Optional.of(slot));
        }
        return node;
    }

    @Test
    void floorplan_routesFromEntrance_throughCorridorAndDoor_toCellNextToShelf() {
        floorplan();
        FloorplanShelf s1 = shelf("S1", 1, 1, 3, 1);
        target("T1", "P1", s1, 1, 1);
        node("R9", NavNodeType.ROUTING, 20, 20); // positioning metadata only; never part of the path

        RouteDTO route = service.findRoute("MA1", null, "T1");

        assertThat(route.getMode()).isEqualTo(RouteDTO.MODE_FLOORPLAN);
        assertThat(route.getMapVersion()).isEqualTo(3);
        assertThat(route.getFromNodeCode()).isEqualTo("ENTRANCE");
        assertThat(route.getToNodeCode()).isEqualTo("T1");
        assertThat(codes(route)).containsExactly("ENTRANCE", "WP1", "WP2", "T1");
        assertThat(route.getPath()).extracting(RouteNodeDTO::getType)
                .containsExactly("ENTRANCE", "WAYPOINT", "WAYPOINT", "TARGET");
        // (8,4) -> west to (3,4) -> north through door (3,3) to (3,2) -> west to (1,2): 5 + 2 + 2 steps.
        assertThat(route.getPath()).extracting(RouteNodeDTO::getX).containsExactly(8.5, 3.5, 3.5, 1.5);
        assertThat(route.getPath()).extracting(RouteNodeDTO::getY).containsExactly(4.5, 4.5, 2.5, 2.5);
        assertThat(route.getPath()).extracting(RouteNodeDTO::getCost).containsExactly(0.0, 5.0, 7.0, 9.0);
        assertThat(route.getTotalCost()).isEqualTo(9.0);
        assertThat(route.getDestination().getStoragePlaceCode()).isEqualTo("P1");
        assertThat(route.getDestination().getRoomNumber()).isEqualTo("MA1-1");
        assertThat(route.getDestination().getShelfCode()).isEqualTo("S1");
        assertThat(route.getDestination().getShelfLevel()).isEqualTo(2);
        assertThat(route.getDestination().getSlot()).extracting("x", "y").containsExactly(1, 1);
        assertThat(route.getDestination().getAccess()).extracting("x", "y").containsExactly(1, 2);
    }

    @Test
    void floorplan_shelvesAreObstacles_blockingTheOnlyApproachMakesRouteUnreachable() {
        floorplan();
        FloorplanShelf s1 = shelf("S1", 1, 1, 3, 1);
        // (1,2) stays a free access cell, but its only free neighbour (2,2) is now a shelf.
        shelf("S2", 2, 2, 1, 1);
        target("T1", "P1", s1, 1, 1);

        assertThatThrownBy(() -> service.findRoute("MA1", null, "T1"))
                .isInstanceOfSatisfying(NoRouteException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(Reason.UNREACHABLE);
                    assertThat(e.getFromNodeCode()).isEqualTo("ENTRANCE");
                    assertThat(e.getToNodeCode()).isEqualTo("T1");
                    assertThat(e.getStoragePlaceCode()).isEqualTo("P1");
                });
    }

    @Test
    void floorplan_destinationInRoomWithoutDoor_isUnreachable() {
        floorplan();
        FloorplanShelf s3 = shelf("S3", 1, 6, 1, 1);
        target("T3", "P3", s3, 1, 6);

        assertThatThrownBy(() -> service.findRoute("MA1", null, "T3"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.UNREACHABLE));
    }

    @Test
    void floorplan_enclosedSlot_isNotAccessible() {
        floorplan();
        FloorplanShelf s4 = shelf("S4", 5, 1, 3, 2);
        target("T4", "P4", s4, 6, 1);

        assertThatThrownBy(() -> service.findRoute("MA1", null, "T4"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.DESTINATION_NOT_ACCESSIBLE));
    }

    @Test
    void floorplan_invalidDestinations() {
        floorplan();
        node("R1", NavNodeType.ROUTING, 4.5, 4.5);
        node("T0", NavNodeType.TARGET, 2.5, 2.5);                  // no storage place
        target("T5", "P5", null, 4, 1);                              // place not on any shelf
        NavNode foreign = target("T6", "P6", shelf("S6", 1, 1, 1, 1), 1, 1);
        WarehouseMap otherMap = new WarehouseMap();
        otherMap.setId(99);
        shelves.getLast().setWarehouseMap(otherMap);                  // slot belongs to another map

        assertThatThrownBy(() -> service.findRoute("MA1", null, "R1"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("TARGET");
        assertThatThrownBy(() -> service.findRoute("MA1", null, "X9"))
                .isInstanceOf(NoSuchElementException.class).hasMessageStartingWith("Node X9");
        assertThatThrownBy(() -> service.findRoute("MA1", null, "T0"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.TARGET_NOT_LINKED));
        assertThatThrownBy(() -> service.findRoute("MA1", null, "T5"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.STORAGE_PLACE_NOT_ON_SHELF));
        assertThatThrownBy(() -> service.findRoute("MA1", null, foreign.getCode()))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.STORAGE_PLACE_NOT_ON_SHELF));
    }

    @Test
    void floorplan_optionalFromBeacon_isUsedAsStart() {
        floorplan();
        FloorplanShelf s1 = shelf("S1", 1, 1, 3, 1);
        target("T1", "P1", s1, 1, 1);
        target("T2", "P2", s1, 3, 1);
        node("R1", NavNodeType.ROUTING, 6.3, 4.7);   // cell (6,4)

        RouteDTO fromRouting = service.findRoute("MA1", "R1", "T1");
        assertThat(fromRouting.getFromNodeCode()).isEqualTo("R1");
        assertThat(fromRouting.getPath().getFirst()).extracting("code", "type", "x", "y")
                .containsExactly("R1", "ROUTING", 6.5, 4.5);
        assertThat(fromRouting.getTotalCost()).isEqualTo(7.0);

        // From TARGET T2 (slot (3,1), access (4,1)/(3,2)) to T1 (access (1,2)): (3,2) -> (1,2).
        RouteDTO fromTarget = service.findRoute("MA1", "T2", "T1");
        assertThat(codes(fromTarget)).containsExactly("T2", "T1");
        assertThat(fromTarget.getPath()).extracting(RouteNodeDTO::getX).containsExactly(3.5, 1.5);
        assertThat(fromTarget.getTotalCost()).isEqualTo(2.0);

        // Same start and destination access cell: two points at the same cell, zero cost.
        RouteDTO same = service.findRoute("MA1", "T1", "T1");
        assertThat(codes(same)).containsExactly("T1", "T1");
        assertThat(same.getTotalCost()).isZero();
    }

    @Test
    void floorplan_startOnObstacle_orBrokenEntrance_isInvalidStart() {
        floorplan();
        FloorplanShelf s1 = shelf("S1", 1, 1, 3, 1);
        target("T1", "P1", s1, 1, 1);
        node("RW", NavNodeType.ROUTING, 4.5, 3.5);   // interior wall cell

        assertThatThrownBy(() -> service.findRoute("MA1", "RW", "T1"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.INVALID_START));

        map.setEntranceX(null);
        assertThatThrownBy(() -> service.findRoute("MA1", null, "T1"))
                .isInstanceOfSatisfying(NoRouteException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.INVALID_START));
    }

    @Test
    void missingMap_orInactiveWarehouse_throwNotFound() {
        when(warehouseRepository.findByNumber("MA2")).thenReturn(Optional.of(warehouse(2, "MA2", "Addr", true)));
        when(warehouseMapRepository.findByWarehouse(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.findRoute("MA2", "R1", "T1"))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("not configured");

        when(warehouseRepository.findByNumber("MA3")).thenReturn(Optional.of(warehouse(3, "MA3", "Addr", false)));
        assertThatThrownBy(() -> service.findRoute("MA3", "R1", "T1"))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("MA3");
    }
}
