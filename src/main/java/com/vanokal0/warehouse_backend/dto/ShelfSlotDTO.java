package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Storage place position on a shelf: absolute grid cell inside the shelf footprint + level (default 0).
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ShelfSlotDTO {
    String storagePlaceCode;
    Integer x;
    Integer y;
    Integer level;
}
