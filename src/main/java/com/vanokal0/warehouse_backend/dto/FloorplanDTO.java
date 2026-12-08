package com.vanokal0.warehouse_backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Visual floorplan document (GET/PUT /api/warehouses/{number}/floorplan). warehouseNumber and shelf roomNumber
 * are read-only. {@code beacons} is write-only: when sent, it replaces the beacon configuration in the same save;
 * when omitted, existing beacons are kept and re-validated. Beacons are never returned here (see BeaconConfigDTO).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class FloorplanDTO {
    String warehouseNumber;
    Integer version;
    Integer width;
    Integer height;
    // height rows of width characters: . void, F floor, C corridor, W exterior wall, I interior wall, D door
    List<String> tiles;
    // Same shape as tiles: '.' or a room key declared in rooms
    List<String> roomCells;
    List<FloorplanRoomDTO> rooms;
    GridCellDTO entrance;
    List<FloorplanShelfDTO> shelves;
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    List<NavNodeDTO> beacons;
}
