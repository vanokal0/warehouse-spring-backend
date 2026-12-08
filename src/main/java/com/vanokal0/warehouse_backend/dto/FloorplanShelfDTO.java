package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

// roomNumber is read-only (derived from the room cells under the shelf).
@Data
@AllArgsConstructor
@NoArgsConstructor
public class FloorplanShelfDTO {
    String code;
    String roomNumber;
    Integer x;
    Integer y;
    Integer width;
    Integer height;
    List<ShelfSlotDTO> storagePlaces;
}
