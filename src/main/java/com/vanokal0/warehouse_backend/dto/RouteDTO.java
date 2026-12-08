package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RouteDTO {
    // Kept for client compatibility; routes are always computed on the grid floorplan.
    public static final String MODE_FLOORPLAN = "FLOORPLAN";

    String warehouseNumber;
    Integer mapVersion;
    String fromNodeCode;
    String toNodeCode;
    // Grid steps in map units (not physical meters).
    Double totalCost;
    List<RouteNodeDTO> path;
    // Always FLOORPLAN (obstacle-aware grid routing).
    String mode;
    // The storage place being navigated to and the cell where the route ends.
    RouteDestinationDTO destination;
}
