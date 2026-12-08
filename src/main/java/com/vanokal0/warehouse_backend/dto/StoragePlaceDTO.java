package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StoragePlaceDTO {
    String code;
    String roomNumber;
    String warehouseNumber;
    // Code of the TARGET node linked to this place, null when not placed on the map.
    String nodeCode;
}
