package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Destination of a floorplan route: TARGET beacon -> storage place -> shelf slot, plus the walkable access cell
// next to the slot where the route ends. Cell coordinates are integer grid cells (x = column, y = row).
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RouteDestinationDTO {
    String nodeCode;
    String storagePlaceCode;
    String roomNumber;
    String shelfCode;
    Integer shelfLevel;
    GridCellDTO slot;
    GridCellDTO access;
}
