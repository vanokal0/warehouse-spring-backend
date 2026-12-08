package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

// Flat, mobile-friendly task card.
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SpotTaskDTO {
    String taskNumber;
    String type;
    String status;
    String warehouseNumber;
    String orderNumber;
    String product;
    Integer quantity;
    Integer orderedQuantity;
    String roomNumber;
    // PLACEMENT: place chosen on completion; SHIPMENT: pick location of the source stock.
    String storagePlaceCode;
    // TARGET nav node linked to storagePlaceCode; usable as the route destination.
    String targetNodeCode;
    String sourcePlacementNumber;
    String lotBookingNumber;
    String lotNumber;
    Integer assignedEmployeeId;
    String assignedEmployeeName;
    // Guest delegation: guest executing the task (no employee assigned) and the responsible employee.
    String guestName;
    Integer guestDelegatedByEmployeeId;
    Instant guestAccessExpiresAt;
    Instant createdAt;
    Instant startedAt;
    Instant completedAt;
    // PLACEMENT: ProductPlacement created on completion.
    String placementNumber;
    // SHIPMENT: ProductShipment created on completion.
    String shipmentNumber;
    Integer version;
}
