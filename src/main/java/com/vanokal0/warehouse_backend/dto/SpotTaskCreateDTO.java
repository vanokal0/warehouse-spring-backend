package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SpotTaskCreateDTO {
    String type;
    // PLACEMENT: required. SHIPMENT: optional, must match the source stock warehouse.
    String warehouseNumber;
    String orderNumber;
    String product;
    Integer quantity;
    // PLACEMENT: not accepted (operator selects room/place on completion). SHIPMENT: optional, must match source room.
    String roomNumber;
    // SHIPMENT only: optional pick location inside the source room.
    String storagePlaceCode;
    // SHIPMENT: placement whose stock is shipped; optional when it can be chosen automatically.
    String sourcePlacementNumber;
    // PLACEMENT: required (legacy placements always reference a lot booking).
    String lotBookingNumber;
    Integer assignedEmployeeId;
}
