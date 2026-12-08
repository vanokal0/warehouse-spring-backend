package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.*;
import com.vanokal0.warehouse_backend.mappers.FloorplanMapper;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.vanokal0.warehouse_backend.TestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FloorplanServiceTest {

    // Room A (x 1..3) | interior wall + door (4,1) | corridor (x 5..6) | entrance door (6,4) on the map edge.
    private static final List<String> TILES = List.of(
            "WWWWWWWW",
            "WFFFDCCW",
            "WFFFICCW",
            "WFFFICCW",
            "WWWWWWDW");
    private static final List<String> ROOM_CELLS = List.of(
            "........",
            ".AAA....",
            ".AAA....",
            ".AAA....",
            "........");

    @Mock
    private WarehouseRepository warehouseRepository;
    @Mock
    private WarehouseMapRepository warehouseMapRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private StoragePlaceRepository storagePlaceRepository;
    @Mock
    private NavNodeRepository navNodeRepository;
    @Mock
    private FloorplanRoomRepository floorplanRoomRepository;
    @Mock
    private FloorplanShelfRepository floorplanShelfRepository;
    @Mock
    private FloorplanShelfSlotRepository floorplanShelfSlotRepository;
    @Mock
    private ActionLogService actionLogService;

    private FloorplanService service;
    private Warehouse warehouse;
    private Room roomA;
    private Room roomB;
    private StoragePlace a01;
    private StoragePlace a02;
    private StoragePlace b01;

    @BeforeEach
    void setUp() {
        service = new FloorplanService(warehouseRepository, warehouseMapRepository, roomRepository,
                storagePlaceRepository, navNodeRepository, floorplanRoomRepository, floorplanShelfRepository,
                floorplanShelfSlotRepository, new FloorplanMapper(), actionLogService);
        warehouse = warehouse(1, "MA1", "Addr", true);
        roomA = room(3, "MA1-1", warehouse, true);
        roomB = room(4, "MA1-2", warehouse, true);
        a01 = storagePlace(7, "A-01", roomA, true);
        a02 = storagePlace(8, "A-02", roomA, true);
        b01 = storagePlace(9, "B-01", roomB, true);
        lenient().when(warehouseRepository.findByNumber("MA1")).thenReturn(Optional.of(warehouse));
        lenient().when(storagePlaceRepository.findByRoom_WarehouseAndIsActiveTrueAndRoom_IsActiveTrueOrderByCodeAsc(warehouse))
                .thenReturn(List.of(a01, a02, b01));
        lenient().when(roomRepository.findByWarehouseId(1)).thenReturn(List.of(roomA, roomB));
    }

    private static FloorplanDTO validDto(Integer version, List<NavNodeDTO> beacons) {
        List<ShelfSlotDTO> slots = new ArrayList<>(List.of(
                new ShelfSlotDTO("a-01", 1, 1, null),
                new ShelfSlotDTO("A-02", 1, 2, 1)));
        List<FloorplanShelfDTO> shelves = new ArrayList<>(List.of(
                new FloorplanShelfDTO("sh-1", null, 1, 1, 1, 3, slots)));
        return new FloorplanDTO(null, version, 8, 5, new ArrayList<>(TILES), new ArrayList<>(ROOM_CELLS),
                new ArrayList<>(List.of(new FloorplanRoomDTO("A", "MA1-1"))), new GridCellDTO(6, 4), shelves,
                beacons == null ? null : new ArrayList<>(beacons));
    }

    private static NavNodeDTO beacon(String code, String type, Double x, Double y, String beaconId, String place) {
        return new NavNodeDTO(code, type, x, y, beaconId, place);
    }

    private static List<NavNodeDTO> validBeacons() {
        return List.of(
                beacon("R1", "ROUTING", 5.5, 2.5, "MOCK-R1", null),
                beacon("T1", "TARGET", 0.0, 0.0, "MOCK-T1", "a-01"));
    }

    private WarehouseMap floorplanMap(int version) {
        WarehouseMap map = new WarehouseMap();
        map.setId(50);
        map.setWarehouse(warehouse);
        map.setWidth(8.0);
        map.setHeight(5.0);
        map.setVersion(version);
        map.setFloorTiles(String.join("\n", TILES));
        map.setFloorRoomCells(String.join("\n", ROOM_CELLS));
        map.setEntranceX(6);
        map.setEntranceY(4);
        return map;
    }

    private static NavNode node(int id, WarehouseMap map, String code, NavNodeType type, double x, double y,
                                StoragePlace place) {
        NavNode node = new NavNode();
        node.setId(id);
        node.setWarehouseMap(map);
        node.setCode(code);
        node.setNodeType(type);
        node.setX(x);
        node.setY(y);
        node.setStoragePlace(place);
        return node;
    }

    private void givenSavesAssignIds() {
        AtomicInteger ids = new AtomicInteger(100);
        lenient().when(warehouseMapRepository.save(any())).thenAnswer(inv -> {
            WarehouseMap m = inv.getArgument(0);
            if (m.getId() == null) m.setId(50);
            return m;
        });
        lenient().when(navNodeRepository.save(any())).thenAnswer(inv -> {
            NavNode n = inv.getArgument(0);
            if (n.getId() == null) n.setId(ids.incrementAndGet());
            return n;
        });
        lenient().when(floorplanShelfRepository.save(any())).thenAnswer(inv -> {
            FloorplanShelf s = inv.getArgument(0);
            if (s.getId() == null) s.setId(ids.incrementAndGet());
            return s;
        });
        lenient().when(floorplanRoomRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(floorplanShelfSlotRepository.saveAll(anyList())).thenAnswer(inv -> new ArrayList<>(inv.<List<?>>getArgument(0)));
    }

    @Nested
    class Read {

        @Test
        void getFloorplan_throwsNotFound_whenWarehouseHasNoFloorplan() {
            when(warehouseMapRepository.findByWarehouse(warehouse)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getFloorplan("MA1"))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessageContaining("Floorplan for warehouse MA1 is not configured");
        }

        @Test
        void getFloorplan_returnsLayoutWithoutBeacons() {
            WarehouseMap map = floorplanMap(2);
            FloorplanRoom room = new FloorplanRoom();
            room.setRoom(roomA);
            room.setRoomKey("A");
            FloorplanShelf shelf = shelf(11, map, "SH-1", 1, 1, 1, 3);
            when(warehouseMapRepository.findByWarehouse(warehouse)).thenReturn(Optional.of(map));
            when(floorplanRoomRepository.findByWarehouseMapOrderByRoomKeyAsc(map)).thenReturn(List.of(room));
            when(floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map)).thenReturn(List.of(shelf));
            when(floorplanShelfSlotRepository.findByShelf_WarehouseMapOrderByIdAsc(map))
                    .thenReturn(List.of(slot(shelf, a01, 1, 1, 0)));

            FloorplanDTO result = service.getFloorplan("MA1");

            assertThat(result.getTiles()).isEqualTo(TILES);
            assertThat(result.getRoomCells()).isEqualTo(ROOM_CELLS);
            assertThat(result.getEntrance()).isEqualTo(new GridCellDTO(6, 4));
            assertThat(result.getRooms()).containsExactly(new FloorplanRoomDTO("A", "MA1-1"));
            assertThat(result.getShelves()).containsExactly(new FloorplanShelfDTO("SH-1", "MA1-1", 1, 1, 1, 3,
                    List.of(new ShelfSlotDTO("A-01", 1, 1, 0))));
            assertThat(result.getBeacons()).isNull();
            verifyNoInteractions(navNodeRepository);
        }
    }

    @Nested
    class SaveFloorplan {

        @Test
        void createsFloorplan_withRoomsShelvesSlots_andTargetDerivedFromSlot() {
            givenSavesAssignIds();
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.empty());

            FloorplanDTO result = service.saveFloorplan("MA1", validDto(null, validBeacons()));

            ArgumentCaptor<WarehouseMap> mapCaptor = ArgumentCaptor.forClass(WarehouseMap.class);
            verify(warehouseMapRepository).save(mapCaptor.capture());
            WarehouseMap saved = mapCaptor.getValue();
            assertThat(saved.getVersion()).isZero();
            assertThat(saved.getWidth()).isEqualTo(8.0);
            assertThat(saved.getFloorTiles()).isEqualTo(String.join("\n", TILES));
            assertThat(saved.getFloorRoomCells()).isEqualTo(String.join("\n", ROOM_CELLS));
            assertThat(saved.getEntranceX()).isEqualTo(6);

            assertThat(result.getRooms()).containsExactly(new FloorplanRoomDTO("A", "MA1-1"));
            assertThat(result.getShelves()).containsExactly(new FloorplanShelfDTO("SH-1", "MA1-1", 1, 1, 1, 3,
                    List.of(new ShelfSlotDTO("A-01", 1, 1, 0), new ShelfSlotDTO("A-02", 1, 2, 1))));
            assertThat(result.getBeacons()).isNull();

            ArgumentCaptor<NavNode> nodeCaptor = ArgumentCaptor.forClass(NavNode.class);
            verify(navNodeRepository, times(2)).save(nodeCaptor.capture());
            NavNode target = nodeCaptor.getAllValues().get(1);
            assertThat(target.getNodeType()).isEqualTo(NavNodeType.TARGET);
            assertThat(target.getStoragePlace()).isSameAs(a01);
            assertThat(target.getX()).isEqualTo(1.5);
            assertThat(target.getY()).isEqualTo(1.5);
            assertThat(target.getBeaconId()).isEqualTo("MOCK-T1");
            verify(actionLogService).logAction(eq(110), eq("CREATE"), eq("WarehouseMap"), eq(50), isNull(), anyMap());
        }

        @Test
        void update_withoutBeacons_keepsBeacons_andMovesTargetWithItsStoragePlace() {
            givenSavesAssignIds();
            WarehouseMap map = floorplanMap(3);
            NavNode routing = node(1, map, "R1", NavNodeType.ROUTING, 5.5, 2.5, null);
            NavNode target = node(2, map, "T1", NavNodeType.TARGET, 1.5, 1.5, a01);
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.of(map));
            when(navNodeRepository.findByWarehouseMapOrderByIdAsc(map)).thenReturn(List.of(routing, target));
            FloorplanDTO dto = validDto(3, null);
            dto.getShelves().getFirst().setStoragePlaces(new ArrayList<>(List.of(new ShelfSlotDTO("A-01", 1, 3, 0))));

            FloorplanDTO result = service.saveFloorplan("MA1", dto);

            assertThat(result.getVersion()).isEqualTo(4);
            assertThat(target.getX()).isEqualTo(1.5);
            assertThat(target.getY()).isEqualTo(3.5);
            assertThat(routing.getX()).isEqualTo(5.5);
            verify(navNodeRepository).deleteAllInBatch(List.of());
            verify(actionLogService).logAction(eq(110), eq("UPDATE"), eq("WarehouseMap"), eq(50), isNull(), anyMap());
        }

        @Test
        void update_withoutBeacons_rejectsExistingTargetWithoutStoragePlace() {
            WarehouseMap map = floorplanMap(3);
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.of(map));
            when(navNodeRepository.findByWarehouseMapOrderByIdAsc(map))
                    .thenReturn(List.of(node(2, map, "T2", NavNodeType.TARGET, 33.0, 18.0, null)));

            assertThatThrownBy(() -> service.saveFloorplan("MA1", validDto(3, null)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Existing beacons conflict")
                    .hasMessageContaining("T2");
            verify(warehouseMapRepository, never()).save(any());
            verifyNoInteractions(actionLogService);
        }

        @Test
        void update_withBeacons_replacesBeaconSet() {
            givenSavesAssignIds();
            WarehouseMap map = floorplanMap(3);
            NavNode staleTarget = node(2, map, "T2", NavNodeType.TARGET, 33.0, 18.0, null);
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.of(map));
            when(navNodeRepository.findByWarehouseMapOrderByIdAsc(map)).thenReturn(List.of(staleTarget));

            service.saveFloorplan("MA1", validDto(3, validBeacons()));

            verify(navNodeRepository).deleteAllInBatch(List.of(staleTarget));
            verify(navNodeRepository, times(2)).save(any());
        }

        @Test
        void rejectsStaleVersion() {
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.of(floorplanMap(4)));

            assertThatThrownBy(() -> service.saveFloorplan("MA1", validDto(3, validBeacons())))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("current version 4");
            verify(warehouseMapRepository, never()).save(any());
            verifyNoInteractions(actionLogService);
        }

        @Test
        void rejectsInvalidRowShape() {
            assertRejected(dto -> dto.getTiles().set(1, "WFFF"), "row 1 must have exactly 8 cells");
        }

        @Test
        void rejectsUnknownTile() {
            assertRejected(dto -> dto.getTiles().set(1, "WFFFDCXW"), "Unknown tile 'X'");
        }

        @Test
        void rejectsExteriorWallInsideBuilding() {
            assertRejected(dto -> dto.getTiles().set(2, "WFFFWCCW"), "Exterior wall (W) at (4, 2)");
        }

        @Test
        void rejectsFloorTouchingOutside() {
            assertRejected(dto -> dto.getTiles().set(0, "WWWWWW.W"), "Walkable tile at (6, 1)");
        }

        @Test
        void rejectsDoorThatIsNotAPassage() {
            assertRejected(dto -> dto.getTiles().set(2, "WFDFICCW"), "Door (D) at (2, 2)");
        }

        @Test
        void rejectsRoomCellOnCorridor() {
            assertRejected(dto -> dto.getRoomCells().set(1, ".AAAAA.."), "Room cell (4, 1) must be a floor tile");
        }

        @Test
        void rejectsUndeclaredRoomKey() {
            assertRejected(dto -> dto.getRoomCells().set(3, ".AAB...."), "undeclared room key 'B'");
        }

        @Test
        void rejectsRoomOfAnotherWarehouse() {
            assertRejected(dto -> dto.getRooms().set(0, new FloorplanRoomDTO("A", "OTHER-1")),
                    "Room OTHER-1 not found in warehouse MA1");
        }

        @Test
        void rejectsDeclaredRoomWithoutCells() {
            assertRejected(dto -> dto.getRooms().add(new FloorplanRoomDTO("B", "MA1-2")), "has no cells");
        }

        @Test
        void rejectsEntranceOnWall() {
            assertRejected(dto -> dto.setEntrance(new GridCellDTO(0, 0)), "Entrance (0, 0) must be a walkable cell");
        }

        @Test
        void rejectsEntranceUnderShelf() {
            assertRejected(dto -> dto.setEntrance(new GridCellDTO(1, 2)), "Entrance (1, 2)");
        }

        @Test
        void rejectsShelfOutsideRoom() {
            assertRejected(dto -> dto.getShelves().getFirst().setX(5), "Shelf SH-1 must stand on floor tiles (F)");
        }

        @Test
        void rejectsOverlappingShelves() {
            assertRejected(dto -> dto.getShelves().add(new FloorplanShelfDTO("SH-2", null, 1, 3, 2, 1, null)),
                    "Shelf SH-2 overlaps shelf SH-1");
        }

        @Test
        void rejectsSlotOutsideShelf() {
            assertRejected(dto -> dto.getShelves().getFirst().getStoragePlaces().set(0, new ShelfSlotDTO("A-01", 2, 1, 0)),
                    "must be positioned on a cell of shelf SH-1");
        }

        @Test
        void rejectsStoragePlaceOfAnotherRoom() {
            assertRejected(dto -> dto.getShelves().getFirst().getStoragePlaces().set(0, new ShelfSlotDTO("B-01", 1, 1, 0)),
                    "Storage place B-01 belongs to room MA1-2");
        }

        @Test
        void rejectsStoragePlacePositionedTwice() {
            assertRejected(dto -> dto.getShelves().getFirst().getStoragePlaces().add(new ShelfSlotDTO("A-01", 1, 3, 0)),
                    "Storage place A-01 is positioned more than once");
        }

        @Test
        void rejectsInaccessibleSlot() {
            assertRejected(dto -> {
                dto.getShelves().getFirst().setWidth(3);
                dto.getShelves().getFirst().getStoragePlaces().set(0, new ShelfSlotDTO("A-01", 2, 2, 0));
            }, "Storage place A-01 at (2, 2) on shelf SH-1 is not accessible");
        }

        @Test
        void rejectsRoutingBeaconOnWall() {
            assertRejected(dto -> dto.getBeacons().set(0, beacon("R1", "ROUTING", 4.5, 2.5, null, null)),
                    "ROUTING beacon R1 at (4.5, 2.5) must be on a walkable cell");
        }

        @Test
        void rejectsRoutingBeaconOnShelf() {
            assertRejected(dto -> dto.getBeacons().set(0, beacon("R1", "ROUTING", 1.2, 2.7, null, null)),
                    "ROUTING beacon R1");
        }

        @Test
        void rejectsTargetWithoutStoragePlace() {
            assertRejected(dto -> dto.getBeacons().set(1, beacon("T1", "TARGET", 1.0, 1.0, null, null)),
                    "TARGET beacon T1 must reference a storage place");
        }

        @Test
        void rejectsTargetForStoragePlaceNotOnShelf() {
            assertRejected(dto -> dto.getBeacons().set(1, beacon("T1", "TARGET", 1.0, 1.0, null, "B-01")),
                    "is not positioned on a shelf");
        }

        @Test
        void rejectsConflictingTargetsForSameStoragePlace() {
            assertRejected(dto -> dto.getBeacons().add(beacon("T2", "TARGET", 1.0, 1.0, null, "A-01")),
                    "Storage place A-01 is referenced by more than one TARGET beacon");
        }

        @Test
        void rejectsDuplicateBeaconId() {
            assertRejected(dto -> dto.getBeacons().add(beacon("R2", "ROUTING", 6.5, 1.5, "MOCK-R1", null)),
                    "Beacon id MOCK-R1 is used by more than one beacon");
        }

        private void assertRejected(Consumer<FloorplanDTO> change, String message) {
            FloorplanDTO dto = validDto(null, validBeacons());
            change.accept(dto);

            assertThatThrownBy(() -> service.saveFloorplan("MA1", dto))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(message);
            verify(warehouseMapRepository, never()).findWithLockByWarehouse(any());
            verify(warehouseMapRepository, never()).save(any());
            verifyNoInteractions(navNodeRepository, actionLogService);
        }
    }

    @Nested
    class SaveBeacons {

        private WarehouseMap map;
        private FloorplanShelf shelf;

        @BeforeEach
        void givenStoredFloorplan() {
            map = floorplanMap(5);
            shelf = shelf(11, map, "SH-1", 1, 1, 1, 3);
            lenient().when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.of(map));
            lenient().when(floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map)).thenReturn(List.of(shelf));
            lenient().when(floorplanShelfSlotRepository.findByShelf_WarehouseMapOrderByIdAsc(map))
                    .thenReturn(List.of(slot(shelf, a01, 1, 2, 0)));
        }

        @Test
        void replacesBeacons_bumpsVersion_andDerivesTargetPosition() {
            givenSavesAssignIds();
            NavNode removed = node(3, map, "R-OLD", NavNodeType.ROUTING, 5.5, 1.5, null);
            when(navNodeRepository.findByWarehouseMapOrderByIdAsc(map)).thenReturn(List.of(removed));

            BeaconConfigDTO result = service.saveBeacons("MA1", new BeaconConfigDTO(null, 5, validBeacons()));

            assertThat(result.getVersion()).isEqualTo(6);
            assertThat(result.getBeacons()).containsExactly(
                    beacon("R1", "ROUTING", 5.5, 2.5, "MOCK-R1", null),
                    beacon("T1", "TARGET", 1.5, 2.5, "MOCK-T1", "A-01"));
            verify(navNodeRepository).deleteAllInBatch(List.of(removed));
            verify(actionLogService).logAction(eq(110), eq("UPDATE"), eq("WarehouseMap"), eq(50), isNull(),
                    eq(Map.of("version", 6, "beacons", 2, "targetBeacons", 1L)));
        }

        @Test
        void rejectsRoutingBeaconOnShelfCell() {
            assertThatThrownBy(() -> service.saveBeacons("MA1", new BeaconConfigDTO(null, 5,
                    List.of(beacon("R1", "ROUTING", 1.5, 3.5, null, null)))))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("not occupied by a shelf");
            verify(warehouseMapRepository, never()).save(any());
        }

        @Test
        void rejectsStaleVersion() {
            assertThatThrownBy(() -> service.saveBeacons("MA1", new BeaconConfigDTO(null, 4, List.of())))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("current version 5");
            verify(warehouseMapRepository, never()).save(any());
        }

        @Test
        void rejectsWarehouseWithoutFloorplan() {
            when(warehouseMapRepository.findWithLockByWarehouse(warehouse)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.saveBeacons("MA1", new BeaconConfigDTO(null, 5, List.of())))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessageContaining("Floorplan for warehouse MA1 is not configured");
            verify(warehouseMapRepository, never()).save(any());
        }
    }

    private static FloorplanShelf shelf(int id, WarehouseMap map, String code, int x, int y, int w, int h) {
        FloorplanShelf shelf = new FloorplanShelf();
        shelf.setId(id);
        shelf.setWarehouseMap(map);
        shelf.setCode(code);
        shelf.setX(x);
        shelf.setY(y);
        shelf.setWidth(w);
        shelf.setHeight(h);
        return shelf;
    }

    private FloorplanShelfSlot slot(FloorplanShelf shelf, StoragePlace place, int x, int y, int level) {
        if (shelf.getRoom() == null) {
            shelf.setRoom(place.getRoom());
        }
        FloorplanShelfSlot slot = new FloorplanShelfSlot();
        slot.setShelf(shelf);
        slot.setStoragePlace(place);
        slot.setX(x);
        slot.setY(y);
        slot.setShelfLevel(level);
        return slot;
    }
}
