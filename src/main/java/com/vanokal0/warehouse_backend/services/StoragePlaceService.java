package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.StoragePlaceDTO;
import com.vanokal0.warehouse_backend.mappers.StoragePlaceMapper;
import com.vanokal0.warehouse_backend.model.NavNode;
import com.vanokal0.warehouse_backend.model.Room;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import com.vanokal0.warehouse_backend.repositories.FloorplanShelfSlotRepository;
import com.vanokal0.warehouse_backend.repositories.NavNodeRepository;
import com.vanokal0.warehouse_backend.repositories.RoomRepository;
import com.vanokal0.warehouse_backend.repositories.StoragePlaceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class StoragePlaceService {
    private static final Integer MANAGER_ID = 110;
    // Barcode/QR friendly: uppercase letters, digits, '.', '_' and '-', max 32 chars.
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9._-]{0,31}$");

    private final StoragePlaceRepository storagePlaceRepository;
    private final RoomRepository roomRepository;
    private final NavNodeRepository navNodeRepository;
    private final FloorplanShelfSlotRepository floorplanShelfSlotRepository;
    private final StoragePlaceMapper storagePlaceMapper;
    private final ActionLogService actionLogService;

    @Autowired
    public StoragePlaceService(StoragePlaceRepository storagePlaceRepository, RoomRepository roomRepository,
                               NavNodeRepository navNodeRepository,
                               FloorplanShelfSlotRepository floorplanShelfSlotRepository,
                               StoragePlaceMapper storagePlaceMapper, ActionLogService actionLogService) {
        this.storagePlaceRepository = storagePlaceRepository;
        this.roomRepository = roomRepository;
        this.navNodeRepository = navNodeRepository;
        this.floorplanShelfSlotRepository = floorplanShelfSlotRepository;
        this.storagePlaceMapper = storagePlaceMapper;
        this.actionLogService = actionLogService;
    }

    public static String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public List<StoragePlaceDTO> getByRoom(String roomNumber) {
        Room room = findActiveRoom(roomNumber);
        List<StoragePlace> places = storagePlaceRepository.findByRoomAndIsActiveTrueOrderByCodeAsc(room);
        Map<String, String> nodeCodeByPlaceCode = places.isEmpty() ? Map.of() :
                navNodeRepository.findByStoragePlaceIn(places).stream()
                        .collect(Collectors.toMap(node -> node.getStoragePlace().getCode(), NavNode::getCode));
        return places.stream()
                .map(place -> storagePlaceMapper.toDTO(place, nodeCodeByPlaceCode.get(place.getCode())))
                .toList();
    }

    @Transactional(readOnly = true)
    public StoragePlaceDTO getByCode(String code) {
        StoragePlace place = findActivePlace(code);
        String nodeCode = navNodeRepository.findByStoragePlace(place).map(NavNode::getCode).orElse(null);
        return storagePlaceMapper.toDTO(place, nodeCode);
    }

    @Transactional
    public StoragePlaceDTO create(String roomNumber, StoragePlaceDTO dto) {
        Room room = findActiveRoom(roomNumber);
        String code = normalizeCode(dto == null ? null : dto.getCode());
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new IllegalArgumentException(
                    "Storage place code must be 1-32 characters: letters, digits, '.', '_' or '-'.");
        }
        if (storagePlaceRepository.existsByCode(code)) {
            throw new IllegalStateException("Storage place with code " + code + " already exists.");
        }

        StoragePlace place = new StoragePlace();
        place.setRoom(room);
        place.setCode(code);
        place.setIsActive(true);
        StoragePlace saved = storagePlaceRepository.save(place);

        actionLogService.logAction(MANAGER_ID, "CREATE", "StoragePlace", saved.getId(), null, toAuditState(saved));
        return storagePlaceMapper.toDTO(saved);
    }

    @Transactional
    public void archive(String code) {
        StoragePlace place = findActivePlace(code);
        navNodeRepository.findByStoragePlace(place).ifPresent(node -> {
            throw new IllegalStateException("Storage place " + place.getCode() + " is linked to TARGET beacon "
                    + node.getCode() + ". Remove the beacon from the floorplan beacon configuration first.");
        });
        floorplanShelfSlotRepository.findByStoragePlace(place).ifPresent(slot -> {
            throw new IllegalStateException("Storage place " + place.getCode() + " is positioned on floorplan shelf "
                    + slot.getShelf().getCode() + ". Remove it from the floorplan first.");
        });
        place.setIsActive(false);
        storagePlaceRepository.save(place);
        actionLogService.logAction(MANAGER_ID, "DELETE", "StoragePlace", place.getId(), toAuditState(place), null);
    }

    private Room findActiveRoom(String roomNumber) {
        return roomRepository.findByRoomNumber(roomNumber)
                .filter(Room::getIsActive)
                .orElseThrow(() -> new NoSuchElementException("Room " + roomNumber + " not found."));
    }

    private StoragePlace findActivePlace(String code) {
        String normalized = normalizeCode(code);
        return storagePlaceRepository.findByCode(normalized)
                .filter(StoragePlace::getIsActive)
                .filter(place -> place.getRoom().getIsActive())
                .orElseThrow(() -> new NoSuchElementException("Storage place " + normalized + " not found."));
    }

    private Map<String, Object> toAuditState(StoragePlace place) {
        Map<String, Object> state = new HashMap<>();
        state.put("code", place.getCode());
        state.put("room", place.getRoom().getRoomNumber());
        return state;
    }
}
