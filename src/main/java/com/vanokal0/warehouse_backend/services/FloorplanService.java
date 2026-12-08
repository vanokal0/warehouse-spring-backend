package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.*;
import com.vanokal0.warehouse_backend.mappers.FloorplanMapper;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Grid floorplan (tiles, rooms, shelves, storage place positions, entrance) and its beacon configuration.
 * Both share the WarehouseMap row and its {@code version}; the floorplan is the only warehouse map model.
 */
@Service
public class FloorplanService {
    private static final Integer MANAGER_ID = 110;
    static final int MAX_DIMENSION = 500;
    static final int MAX_SHELF_LEVEL = 99;
    private static final int MAX_NODE_CODE_LENGTH = 32;
    private static final int MAX_BEACON_ID_LENGTH = 64;
    private static final Pattern SHELF_CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9._-]{0,31}$");

    private final WarehouseRepository warehouseRepository;
    private final WarehouseMapRepository warehouseMapRepository;
    private final RoomRepository roomRepository;
    private final StoragePlaceRepository storagePlaceRepository;
    private final NavNodeRepository navNodeRepository;
    private final FloorplanRoomRepository floorplanRoomRepository;
    private final FloorplanShelfRepository floorplanShelfRepository;
    private final FloorplanShelfSlotRepository floorplanShelfSlotRepository;
    private final FloorplanMapper floorplanMapper;
    private final ActionLogService actionLogService;

    @Autowired
    public FloorplanService(WarehouseRepository warehouseRepository, WarehouseMapRepository warehouseMapRepository,
                            RoomRepository roomRepository, StoragePlaceRepository storagePlaceRepository,
                            NavNodeRepository navNodeRepository, FloorplanRoomRepository floorplanRoomRepository,
                            FloorplanShelfRepository floorplanShelfRepository,
                            FloorplanShelfSlotRepository floorplanShelfSlotRepository, FloorplanMapper floorplanMapper,
                                                        ActionLogService actionLogService) {
        this.warehouseRepository = warehouseRepository;
        this.warehouseMapRepository = warehouseMapRepository;
        this.roomRepository = roomRepository;
        this.storagePlaceRepository = storagePlaceRepository;
        this.navNodeRepository = navNodeRepository;
        this.floorplanRoomRepository = floorplanRoomRepository;
        this.floorplanShelfRepository = floorplanShelfRepository;
        this.floorplanShelfSlotRepository = floorplanShelfSlotRepository;
        this.floorplanMapper = floorplanMapper;
        this.actionLogService = actionLogService;
    }

    @Transactional(readOnly = true)
    public FloorplanDTO getFloorplan(String warehouseNumber) {
        WarehouseMap map = findFloorplanMap(findActiveWarehouse(warehouseNumber), warehouseNumber);
        return floorplanMapper.toDTO(map,
                floorplanRoomRepository.findByWarehouseMapOrderByRoomKeyAsc(map),
                floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map),
                floorplanShelfSlotRepository.findByShelf_WarehouseMapOrderByIdAsc(map));
    }

    @Transactional(readOnly = true)
    public BeaconConfigDTO getBeacons(String warehouseNumber) {
        WarehouseMap map = findFloorplanMap(findActiveWarehouse(warehouseNumber), warehouseNumber);
        return floorplanMapper.toBeaconConfigDTO(map, navNodeRepository.findByWarehouseMapOrderByIdAsc(map));
    }

    /**
     * Creates or fully replaces the floorplan. Shelves are matched by code (ids stay stable); rooms and storage
     * place positions are replaced. TARGET beacons follow their storage place position. When {@code beacons} is
     * present it replaces the beacon set (400 on invalid beacons); otherwise existing beacons must stay valid (409).
     */
    @Transactional
    public FloorplanDTO saveFloorplan(String warehouseNumber, FloorplanDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Floorplan is required.");
        }
        Warehouse warehouse = findActiveWarehouse(warehouseNumber);
        Map<String, StoragePlace> placesByCode = findPlacesByCode(warehouse);
        Layout layout = buildLayout(dto, warehouse, placesByCode);
        List<BeaconPlan> beaconPlans = dto.getBeacons() == null ? null
                : validateBeacons(normalizeBeacons(dto.getBeacons()), layout, placesByCode, IllegalArgumentException::new);

        Optional<WarehouseMap> existing = warehouseMapRepository.findWithLockByWarehouse(warehouse);
        WarehouseMap map;
        if (existing.isPresent()) {
            map = existing.get();
            checkVersion(map, dto.getVersion(), warehouseNumber);
            map.setVersion(map.getVersion() + 1);
        } else {
            map = new WarehouseMap();
            map.setWarehouse(warehouse);
            map.setVersion(0);
        }
        boolean replaceBeacons = beaconPlans != null;
        if (!replaceBeacons) {
            List<NavNode> current = existing.isPresent() ? navNodeRepository.findByWarehouseMapOrderByIdAsc(map) : List.of();
            beaconPlans = validateBeacons(normalizeBeacons(current.stream().map(FloorplanMapper::toDTO).toList()),
                    layout, placesByCode, message -> new IllegalStateException("Existing beacons conflict with the "
                            + "floorplan: " + message + " Send \"beacons\" together with the floorplan to fix them."));
        }

        map.setWidth((double) layout.grid().width());
        map.setHeight((double) layout.grid().height());
        map.setFloorTiles(layout.grid().encodeTiles());
        map.setFloorRoomCells(layout.grid().encodeRoomCells());
        map.setEntranceX(layout.entranceX());
        map.setEntranceY(layout.entranceY());
        map = warehouseMapRepository.save(map);

        List<FloorplanRoom> rooms = saveRooms(map, layout);
        List<FloorplanShelf> shelves = new ArrayList<>();
        List<FloorplanShelfSlot> slots = new ArrayList<>();
        saveShelves(map, layout, shelves, slots);
        List<NavNode> nodes = applyBeacons(map, beaconPlans);

        Map<String, Object> newState = new HashMap<>();
        newState.put("version", map.getVersion());
        newState.put("floorplan", true);
        newState.put("width", layout.grid().width());
        newState.put("height", layout.grid().height());
        newState.put("rooms", rooms.size());
        newState.put("shelves", shelves.size());
        newState.put("storagePlaces", slots.size());
        newState.put("beacons", nodes.size());
        newState.put("beaconsReplaced", replaceBeacons);
        actionLogService.logAction(MANAGER_ID, existing.isPresent() ? "UPDATE" : "CREATE", "WarehouseMap",
                map.getId(), null, newState);

        return floorplanMapper.toDTO(map, rooms, shelves, slots);
    }

    /** Replaces the beacon set of a floorplan map (nodes upserted by code, missing ones deleted). */
    @Transactional
    public BeaconConfigDTO saveBeacons(String warehouseNumber, BeaconConfigDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Beacon configuration is required.");
        }
        Warehouse warehouse = findActiveWarehouse(warehouseNumber);
        Map<String, StoragePlace> placesByCode = findPlacesByCode(warehouse);
        List<NavNodeDTO> beacons = normalizeBeacons(dto.getBeacons() == null ? List.of() : dto.getBeacons());

        WarehouseMap map = warehouseMapRepository.findWithLockByWarehouse(warehouse)
                .orElseThrow(() -> new NoSuchElementException("Floorplan for warehouse " + warehouseNumber
                        + " is not configured; create it with PUT /floorplan."));
        checkVersion(map, dto.getVersion(), warehouseNumber);
        List<BeaconPlan> plans = validateBeacons(beacons, storedLayout(map), placesByCode, IllegalArgumentException::new);

        map.setVersion(map.getVersion() + 1);
        map = warehouseMapRepository.save(map);
        List<NavNode> nodes = applyBeacons(map, plans);

        Map<String, Object> newState = new HashMap<>();
        newState.put("version", map.getVersion());
        newState.put("beacons", nodes.size());
        newState.put("targetBeacons", plans.stream().filter(plan -> plan.type() == NavNodeType.TARGET).count());
        actionLogService.logAction(MANAGER_ID, "UPDATE", "WarehouseMap", map.getId(), null, newState);

        return floorplanMapper.toBeaconConfigDTO(map, nodes);
    }

    // ---- floorplan validation ----

    private Layout buildLayout(FloorplanDTO dto, Warehouse warehouse, Map<String, StoragePlace> placesByCode) {
        int width = requireDimension(dto.getWidth(), "width");
        int height = requireDimension(dto.getHeight(), "height");
        FloorplanGrid grid = FloorplanGrid.parse(width, height, dto.getTiles(), dto.getRoomCells());
        grid.validateStructure();

        Map<Character, Room> roomsByKey = validateRooms(dto.getRooms(), grid, warehouse);
        int[][] occupied = new int[height][width];
        List<ShelfPlan> shelves = validateShelves(dto.getShelves(), grid, roomsByKey, occupied);

        GridCellDTO entrance = dto.getEntrance();
        if (entrance == null || entrance.getX() == null || entrance.getY() == null) {
            throw new IllegalArgumentException("Floorplan entrance {x, y} is required.");
        }
        int ex = entrance.getX();
        int ey = entrance.getY();
        if (!isFreeCell(grid, occupied, ex, ey)) {
            throw new IllegalArgumentException("Entrance (" + ex + ", " + ey + ") must be a walkable cell (F, C or D)"
                    + " not occupied by a shelf.");
        }

        Map<String, SlotPlan> slotsByPlaceCode = new HashMap<>();
        for (int i = 0; i < shelves.size(); i++) {
            ShelfPlan shelf = shelves.get(i);
            List<ShelfSlotDTO> slotDtos = Optional.ofNullable(dto.getShelves().get(i).getStoragePlaces()).orElse(List.of());
            Set<String> positions = new HashSet<>();
            for (ShelfSlotDTO slotDto : slotDtos) {
                SlotPlan slot = validateSlot(slotDto, shelf, grid, occupied, placesByCode);
                if (slotsByPlaceCode.containsKey(slot.place().getCode())) {
                    throw new IllegalArgumentException("Storage place " + slot.place().getCode()
                            + " is positioned more than once.");
                }
                if (!positions.add(slot.x() + ":" + slot.y() + ":" + slot.level())) {
                    throw new IllegalArgumentException("Shelf " + shelf.code() + " already has a storage place at ("
                            + slot.x() + ", " + slot.y() + ") level " + slot.level() + ".");
                }
                slotsByPlaceCode.put(slot.place().getCode(), slot);
                shelf.slots().add(slot);
            }
        }
        return new Layout(grid, roomsByKey, shelves, ex, ey, occupied, slotsByPlaceCode);
    }

    private Map<Character, Room> validateRooms(List<FloorplanRoomDTO> roomDtos, FloorplanGrid grid, Warehouse warehouse) {
        Map<String, Room> warehouseRooms = roomRepository.findByWarehouseId(warehouse.getId()).stream()
                .filter(room -> Boolean.TRUE.equals(room.getIsActive()))
                .collect(Collectors.toMap(Room::getRoomNumber, Function.identity()));
        Map<Character, Room> roomsByKey = new LinkedHashMap<>();
        Set<Integer> roomIds = new HashSet<>();
        for (FloorplanRoomDTO roomDto : roomDtos == null ? List.<FloorplanRoomDTO>of() : roomDtos) {
            if (roomDto == null) {
                throw new IllegalArgumentException("Room entries must not be null.");
            }
            String key = trimToNull(roomDto.getKey());
            if (key == null || key.length() != 1 || !FloorplanGrid.isRoomKey(key.charAt(0))) {
                throw new IllegalArgumentException("Room key must be a single letter or digit.");
            }
            String roomNumber = trimToNull(roomDto.getRoomNumber());
            Room room = warehouseRooms.get(roomNumber);
            if (room == null) {
                throw new IllegalArgumentException("Room " + roomNumber + " not found in warehouse "
                        + warehouse.getNumber() + ".");
            }
            if (roomsByKey.containsKey(key.charAt(0))) {
                throw new IllegalArgumentException("Duplicate room key '" + key + "'.");
            }
            if (!roomIds.add(room.getId())) {
                throw new IllegalArgumentException("Room " + roomNumber + " is drawn under more than one key.");
            }
            roomsByKey.put(key.charAt(0), room);
        }

        Set<Character> usedKeys = new HashSet<>();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                char key = grid.roomKeyAt(x, y);
                if (key == FloorplanGrid.NO_ROOM) {
                    continue;
                }
                if (!roomsByKey.containsKey(key)) {
                    throw new IllegalArgumentException("Room cell (" + x + ", " + y + ") uses undeclared room key '"
                            + key + "'.");
                }
                if (grid.tileAt(x, y) != FloorTile.FLOOR) {
                    throw new IllegalArgumentException("Room cell (" + x + ", " + y + ") must be a floor tile (F).");
                }
                usedKeys.add(key);
            }
        }
        roomsByKey.forEach((key, room) -> {
            if (!usedKeys.contains(key)) {
                throw new IllegalArgumentException("Room " + room.getRoomNumber() + " (key '" + key + "') has no cells.");
            }
        });
        return roomsByKey;
    }

    private List<ShelfPlan> validateShelves(List<FloorplanShelfDTO> shelfDtos, FloorplanGrid grid,
                                            Map<Character, Room> roomsByKey, int[][] occupied) {
        List<ShelfPlan> shelves = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (FloorplanShelfDTO shelfDto : shelfDtos == null ? List.<FloorplanShelfDTO>of() : shelfDtos) {
            if (shelfDto == null) {
                throw new IllegalArgumentException("Shelf entries must not be null.");
            }
            String code = StoragePlaceService.normalizeCode(shelfDto.getCode());
            if (code == null || !SHELF_CODE_PATTERN.matcher(code).matches()) {
                throw new IllegalArgumentException("Shelf code must be 1-32 characters: letters, digits, '.', '_' or '-'.");
            }
            shelfDto.setCode(code);
            if (!codes.add(code)) {
                throw new IllegalArgumentException("Duplicate shelf code " + code + ".");
            }
            Integer x = shelfDto.getX(), y = shelfDto.getY(), w = shelfDto.getWidth(), h = shelfDto.getHeight();
            if (x == null || y == null || w == null || h == null || w <= 0 || h <= 0 || x < 0 || y < 0
                    || x + w > grid.width() || y + h > grid.height()) {
                throw new IllegalArgumentException("Shelf " + code + " needs x, y, width > 0, height > 0 and must lie"
                        + " within the floorplan.");
            }
            char key = grid.roomKeyAt(x, y);
            int index = shelves.size() + 1;
            for (int cy = y; cy < y + h; cy++) {
                for (int cx = x; cx < x + w; cx++) {
                    if (key == FloorplanGrid.NO_ROOM || grid.tileAt(cx, cy) != FloorTile.FLOOR
                            || grid.roomKeyAt(cx, cy) != key) {
                        throw new IllegalArgumentException("Shelf " + code + " must stand on floor tiles (F) of a"
                                + " single room; cell (" + cx + ", " + cy + ") does not.");
                    }
                    if (occupied[cy][cx] != 0) {
                        throw new IllegalArgumentException("Shelf " + code + " overlaps shelf "
                                + shelves.get(occupied[cy][cx] - 1).code() + ".");
                    }
                    occupied[cy][cx] = index;
                }
            }
            shelves.add(new ShelfPlan(code, roomsByKey.get(key), x, y, w, h, new ArrayList<>()));
        }
        return shelves;
    }

    private SlotPlan validateSlot(ShelfSlotDTO slotDto, ShelfPlan shelf, FloorplanGrid grid, int[][] occupied,
                                  Map<String, StoragePlace> placesByCode) {
        if (slotDto == null) {
            throw new IllegalArgumentException("Storage place entries of shelf " + shelf.code() + " must not be null.");
        }
        String code = trimToNull(StoragePlaceService.normalizeCode(slotDto.getStoragePlaceCode()));
        if (code == null) {
            throw new IllegalArgumentException("storagePlaceCode is required for every storage place of shelf "
                    + shelf.code() + ".");
        }
        StoragePlace place = placesByCode.get(code);
        if (place == null) {
            throw new IllegalArgumentException("Storage place " + code + " not found in this warehouse.");
        }
        if (!place.getRoom().getId().equals(shelf.room().getId())) {
            throw new IllegalArgumentException("Storage place " + code + " belongs to room "
                    + place.getRoom().getRoomNumber() + ", but shelf " + shelf.code() + " is in room "
                    + shelf.room().getRoomNumber() + ".");
        }
        Integer x = slotDto.getX(), y = slotDto.getY();
        if (x == null || y == null || x < shelf.x() || y < shelf.y()
                || x >= shelf.x() + shelf.width() || y >= shelf.y() + shelf.height()) {
            throw new IllegalArgumentException("Storage place " + code + " must be positioned on a cell of shelf "
                    + shelf.code() + ".");
        }
        int level = slotDto.getLevel() == null ? 0 : slotDto.getLevel();
        if (level < 0 || level > MAX_SHELF_LEVEL) {
            throw new IllegalArgumentException("Shelf level of storage place " + code + " must be between 0 and "
                    + MAX_SHELF_LEVEL + ".");
        }
        boolean accessible = isFreeCell(grid, occupied, x - 1, y) || isFreeCell(grid, occupied, x + 1, y)
                || isFreeCell(grid, occupied, x, y - 1) || isFreeCell(grid, occupied, x, y + 1);
        if (!accessible) {
            throw new IllegalArgumentException("Storage place " + code + " at (" + x + ", " + y + ") on shelf "
                    + shelf.code() + " is not accessible: no adjacent walkable cell outside shelves.");
        }
        return new SlotPlan(place, x, y, level);
    }

    // ---- beacons ----

    private List<NavNodeDTO> normalizeBeacons(List<NavNodeDTO> beacons) {
        List<NavNodeDTO> normalized = new ArrayList<>();
        for (NavNodeDTO beacon : beacons) {
            if (beacon == null) {
                throw new IllegalArgumentException("Beacon entries must not be null.");
            }
            normalized.add(new NavNodeDTO(
                    trimToNull(beacon.getCode()),
                    beacon.getType() == null ? null : beacon.getType().trim().toUpperCase(Locale.ROOT),
                    beacon.getX(),
                    beacon.getY(),
                    trimToNull(beacon.getBeaconId()),
                    trimToNull(StoragePlaceService.normalizeCode(beacon.getStoragePlaceCode()))));
        }
        return normalized;
    }

    /**
     * ROUTING: free position on a walkable cell outside shelves, no storage place. TARGET: must reference an
     * active storage place of the warehouse that is positioned on a shelf; its coordinates are derived from that
     * position (cell centre), request coordinates are ignored. Codes and beacon ids are unique; a storage place
     * has at most one TARGET.
     */
    private List<BeaconPlan> validateBeacons(List<NavNodeDTO> beacons, Layout layout,
                                             Map<String, StoragePlace> placesByCode,
                                             Function<String, RuntimeException> error) {
        Set<String> codes = new HashSet<>();
        Set<String> beaconIds = new HashSet<>();
        Set<String> linkedPlaces = new HashSet<>();
        FloorplanGrid grid = layout.grid();
        List<BeaconPlan> plans = new ArrayList<>();
        for (NavNodeDTO beacon : beacons) {
            String code = beacon.getCode();
            if (code == null || code.length() > MAX_NODE_CODE_LENGTH) {
                throw error.apply("Beacon code is required and must be at most " + MAX_NODE_CODE_LENGTH + " characters.");
            }
            if (!codes.add(code)) {
                throw error.apply("Duplicate beacon code " + code + ".");
            }
            NavNodeType type;
            try {
                type = NavNodeType.valueOf(Objects.requireNonNull(beacon.getType()));
            } catch (RuntimeException e) {
                throw error.apply("Beacon " + code + " type must be TARGET or ROUTING.");
            }
            String beaconId = beacon.getBeaconId();
            if (beaconId != null) {
                if (beaconId.length() > MAX_BEACON_ID_LENGTH) {
                    throw error.apply("Beacon id of " + code + " must be at most " + MAX_BEACON_ID_LENGTH + " characters.");
                }
                if (!beaconIds.add(beaconId)) {
                    throw error.apply("Beacon id " + beaconId + " is used by more than one beacon.");
                }
            }
            String placeCode = beacon.getStoragePlaceCode();
            if (type == NavNodeType.ROUTING) {
                if (placeCode != null) {
                    throw error.apply("Only TARGET beacons can reference a storage place (beacon " + code + ").");
                }
                Double x = beacon.getX(), y = beacon.getY();
                if (!isWithin(x, grid.width()) || !isWithin(y, grid.height())) {
                    throw error.apply("ROUTING beacon " + code + " must lie within the floorplan (0 <= x < "
                            + grid.width() + ", 0 <= y < " + grid.height() + ").");
                }
                if (!isFreeCell(grid, layout.occupied(), (int) Math.floor(x), (int) Math.floor(y))) {
                    throw error.apply("ROUTING beacon " + code + " at (" + x + ", " + y + ") must be on a walkable"
                            + " cell (F, C or D) not occupied by a shelf.");
                }
                plans.add(new BeaconPlan(code, type, x, y, beaconId, null));
            } else {
                if (placeCode == null) {
                    throw error.apply("TARGET beacon " + code + " must reference a storage place.");
                }
                StoragePlace place = placesByCode.get(placeCode);
                if (place == null) {
                    throw error.apply("Storage place " + placeCode + " of TARGET beacon " + code
                            + " not found in this warehouse.");
                }
                if (!linkedPlaces.add(placeCode)) {
                    throw error.apply("Storage place " + placeCode + " is referenced by more than one TARGET beacon.");
                }
                SlotPlan slot = layout.slotsByPlaceCode().get(placeCode);
                if (slot == null) {
                    throw error.apply("Storage place " + placeCode + " of TARGET beacon " + code
                            + " is not positioned on a shelf of the floorplan.");
                }
                plans.add(new BeaconPlan(code, type, slot.x() + 0.5, slot.y() + 0.5, beaconId, place));
            }
        }
        return plans;
    }

    private List<NavNode> applyBeacons(WarehouseMap map, List<BeaconPlan> plans) {
        Map<String, NavNode> current = navNodeRepository.findByWarehouseMapOrderByIdAsc(map).stream()
                .collect(Collectors.toMap(NavNode::getCode, Function.identity()));
        Set<String> requested = plans.stream().map(BeaconPlan::code).collect(Collectors.toSet());
        navNodeRepository.deleteAllInBatch(current.values().stream()
                .filter(node -> !requested.contains(node.getCode()))
                .toList());
        List<NavNode> saved = new ArrayList<>();
        for (BeaconPlan plan : plans) {
            NavNode node = current.getOrDefault(plan.code(), new NavNode());
            node.setWarehouseMap(map);
            node.setCode(plan.code());
            node.setNodeType(plan.type());
            node.setX(plan.x());
            node.setY(plan.y());
            node.setBeaconId(plan.beaconId());
            node.setStoragePlace(plan.place());
            saved.add(navNodeRepository.save(node));
        }
        return saved;
    }

    // ---- persistence ----

    private List<FloorplanRoom> saveRooms(WarehouseMap map, Layout layout) {
        floorplanRoomRepository.deleteAllInBatch(floorplanRoomRepository.findByWarehouseMapOrderByRoomKeyAsc(map));
        List<FloorplanRoom> rooms = new ArrayList<>();
        layout.roomsByKey().forEach((key, room) -> {
            FloorplanRoom floorplanRoom = new FloorplanRoom();
            floorplanRoom.setWarehouseMap(map);
            floorplanRoom.setRoom(room);
            floorplanRoom.setRoomKey(String.valueOf(key));
            rooms.add(floorplanRoom);
        });
        return floorplanRoomRepository.saveAll(rooms);
    }

    private void saveShelves(WarehouseMap map, Layout layout, List<FloorplanShelf> shelvesOut,
                             List<FloorplanShelfSlot> slotsOut) {
        floorplanShelfSlotRepository.deleteAllInBatch(floorplanShelfSlotRepository.findByShelf_WarehouseMapOrderByIdAsc(map));
        Map<String, FloorplanShelf> current = floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map).stream()
                .collect(Collectors.toMap(FloorplanShelf::getCode, Function.identity()));
        Set<String> requested = layout.shelves().stream().map(ShelfPlan::code).collect(Collectors.toSet());
        floorplanShelfRepository.deleteAllInBatch(current.values().stream()
                .filter(shelf -> !requested.contains(shelf.getCode()))
                .toList());

        List<ShelfPlan> plans = layout.shelves().stream().sorted(Comparator.comparing(ShelfPlan::code)).toList();
        for (ShelfPlan plan : plans) {
            FloorplanShelf shelf = current.getOrDefault(plan.code(), new FloorplanShelf());
            shelf.setWarehouseMap(map);
            shelf.setRoom(plan.room());
            shelf.setCode(plan.code());
            shelf.setX(plan.x());
            shelf.setY(plan.y());
            shelf.setWidth(plan.width());
            shelf.setHeight(plan.height());
            shelf = floorplanShelfRepository.save(shelf);
            shelvesOut.add(shelf);
            for (SlotPlan slotPlan : plan.slots()) {
                FloorplanShelfSlot slot = new FloorplanShelfSlot();
                slot.setShelf(shelf);
                slot.setStoragePlace(slotPlan.place());
                slot.setX(slotPlan.x());
                slot.setY(slotPlan.y());
                slot.setShelfLevel(slotPlan.level());
                slotsOut.add(slot);
            }
        }
        List<FloorplanShelfSlot> savedSlots = floorplanShelfSlotRepository.saveAll(slotsOut);
        slotsOut.clear();
        slotsOut.addAll(savedSlots);
    }

    private Layout storedLayout(WarehouseMap map) {
        FloorplanGrid grid = FloorplanGrid.fromMap(map);
        int[][] occupied = new int[grid.height()][grid.width()];
        List<FloorplanShelf> shelves = floorplanShelfRepository.findByWarehouseMapOrderByCodeAsc(map);
        for (int i = 0; i < shelves.size(); i++) {
            FloorplanShelf shelf = shelves.get(i);
            for (int cy = shelf.getY(); cy < shelf.getY() + shelf.getHeight(); cy++) {
                for (int cx = shelf.getX(); cx < shelf.getX() + shelf.getWidth(); cx++) {
                    if (grid.inBounds(cx, cy)) {
                        occupied[cy][cx] = i + 1;
                    }
                }
            }
        }
        Map<String, SlotPlan> slotsByPlaceCode = new HashMap<>();
        for (FloorplanShelfSlot slot : floorplanShelfSlotRepository.findByShelf_WarehouseMapOrderByIdAsc(map)) {
            slotsByPlaceCode.put(slot.getStoragePlace().getCode(),
                    new SlotPlan(slot.getStoragePlace(), slot.getX(), slot.getY(), slot.getShelfLevel()));
        }
        return new Layout(grid, Map.of(), List.of(), map.getEntranceX(), map.getEntranceY(), occupied, slotsByPlaceCode);
    }

    // ---- helpers ----

    private Warehouse findActiveWarehouse(String number) {
        return warehouseRepository.findByNumber(number)
                .filter(Warehouse::getIsActive)
                .orElseThrow(() -> new NoSuchElementException("Warehouse with number " + number + " not found"));
    }

    private WarehouseMap findFloorplanMap(Warehouse warehouse, String warehouseNumber) {
        return warehouseMapRepository.findByWarehouse(warehouse)
                .orElseThrow(() -> new NoSuchElementException(
                        "Floorplan for warehouse " + warehouseNumber + " is not configured."));
    }

    private Map<String, StoragePlace> findPlacesByCode(Warehouse warehouse) {
        return storagePlaceRepository.findByRoom_WarehouseAndIsActiveTrueAndRoom_IsActiveTrueOrderByCodeAsc(warehouse)
                .stream()
                .collect(Collectors.toMap(StoragePlace::getCode, Function.identity()));
    }

    private static void checkVersion(WarehouseMap map, Integer requested, String warehouseNumber) {
        if (!Objects.equals(map.getVersion(), requested)) {
            throw new IllegalStateException("Map of warehouse " + warehouseNumber + " was changed by someone else"
                    + " (current version " + map.getVersion() + "). Reload the map and try again.");
        }
    }

    private static int requireDimension(Integer value, String name) {
        if (value == null || value < 1 || value > MAX_DIMENSION) {
            throw new IllegalArgumentException("Floorplan " + name + " must be an integer between 1 and "
                    + MAX_DIMENSION + ".");
        }
        return value;
    }

    private static boolean isFreeCell(FloorplanGrid grid, int[][] occupied, int x, int y) {
        return grid.inBounds(x, y) && grid.isWalkable(x, y) && occupied[y][x] == 0;
    }

    private static boolean isWithin(Double value, int max) {
        return value != null && Double.isFinite(value) && value >= 0 && value < max;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Layout(FloorplanGrid grid, Map<Character, Room> roomsByKey, List<ShelfPlan> shelves,
                          int entranceX, int entranceY, int[][] occupied, Map<String, SlotPlan> slotsByPlaceCode) {
    }

    private record ShelfPlan(String code, Room room, int x, int y, int width, int height, List<SlotPlan> slots) {
    }

    private record SlotPlan(StoragePlace place, int x, int y, int level) {
    }

    private record BeaconPlan(String code, NavNodeType type, double x, double y, String beaconId, StoragePlace place) {
    }
}
