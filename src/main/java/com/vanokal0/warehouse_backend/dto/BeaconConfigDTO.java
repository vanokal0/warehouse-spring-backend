package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

// Manager-only beacon configuration of a floorplan map (GET/PUT /api/warehouses/{number}/beacons).
@Data
@AllArgsConstructor
@NoArgsConstructor
public class BeaconConfigDTO {
    String warehouseNumber;
    Integer version;
    List<NavNodeDTO> beacons;
}
