package com.vanokal0.warehouse_backend.mappers;

import com.vanokal0.warehouse_backend.dto.*;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.services.FloorplanGrid;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class FloorplanMapper {

    public FloorplanDTO toDTO(WarehouseMap map, List<FloorplanRoom> rooms, List<FloorplanShelf> shelves,
                              List<FloorplanShelfSlot> slots) {
        Map<Integer, List<FloorplanShelfSlot>> slotsByShelfId = slots.stream()
                .collect(Collectors.groupingBy(slot -> slot.getShelf().getId()));
        return new FloorplanDTO(
                map.getWarehouse().getNumber(),
                map.getVersion(),
                map.getWidth().intValue(),
                map.getHeight().intValue(),
                FloorplanGrid.split(map.getFloorTiles()),
                FloorplanGrid.split(map.getFloorRoomCells()),
                rooms.stream().map(room -> new FloorplanRoomDTO(room.getRoomKey(), room.getRoom().getRoomNumber())).toList(),
                new GridCellDTO(map.getEntranceX(), map.getEntranceY()),
                shelves.stream()
                        .map(shelf -> toDTO(shelf, slotsByShelfId.getOrDefault(shelf.getId(), List.of())))
                        .toList(),
                null
        );
    }

    public BeaconConfigDTO toBeaconConfigDTO(WarehouseMap map, List<NavNode> nodes) {
        return new BeaconConfigDTO(map.getWarehouse().getNumber(), map.getVersion(),
                nodes.stream().map(FloorplanMapper::toDTO).toList());
    }

    public static NavNodeDTO toDTO(NavNode node) {
        return new NavNodeDTO(
                node.getCode(),
                node.getNodeType().name(),
                node.getX(),
                node.getY(),
                node.getBeaconId(),
                node.getStoragePlace() == null ? null : node.getStoragePlace().getCode()
        );
    }

    private FloorplanShelfDTO toDTO(FloorplanShelf shelf, List<FloorplanShelfSlot> slots) {
        return new FloorplanShelfDTO(
                shelf.getCode(),
                shelf.getRoom().getRoomNumber(),
                shelf.getX(),
                shelf.getY(),
                shelf.getWidth(),
                shelf.getHeight(),
                slots.stream()
                        .map(slot -> new ShelfSlotDTO(slot.getStoragePlace().getCode(), slot.getX(), slot.getY(),
                                slot.getShelfLevel()))
                        .toList()
        );
    }
}
