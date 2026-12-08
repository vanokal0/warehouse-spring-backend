package com.vanokal0.warehouse_backend.mappers;

import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.model.Employee;
import com.vanokal0.warehouse_backend.model.LotBooking;
import com.vanokal0.warehouse_backend.model.SpotTask;
import org.springframework.stereotype.Component;

@Component
public class SpotTaskMapper implements ModelDTOMapper<SpotTask, SpotTaskDTO> {
    @Override
    public SpotTaskDTO toDTO(SpotTask task) {
        return toDTO(task, null, null);
    }

    public SpotTaskDTO toDTO(SpotTask task, String targetNodeCode, String sourcePlacementNumber) {
        Employee employee = task.getAssignedEmployee();
        LotBooking booking = task.getLotBooking();
        return new SpotTaskDTO(
                task.getTaskNumber(),
                task.getTaskType().name(),
                task.getStatus().name(),
                task.getWarehouse().getNumber(),
                task.getOrderProduct().getOrder().getOrderNumber(),
                task.getOrderProduct().getConcreteProduct().getProductName(),
                task.getQuantity(),
                task.getOrderProduct().getProductQuantity(),
                task.getRoom() == null ? null : task.getRoom().getRoomNumber(),
                task.getStoragePlace() == null ? null : task.getStoragePlace().getCode(),
                targetNodeCode,
                sourcePlacementNumber,
                booking == null ? null : booking.getBookingNumber(),
                booking == null || booking.getParkingLot() == null ? null : booking.getParkingLot().getLotNumber(),
                employee == null ? null : employee.getId(),
                employee == null ? null : employee.getFirstName() + " " + employee.getLastName(),
                task.getGuestName(),
                task.getGuestDelegatedBy() == null ? null : task.getGuestDelegatedBy().getId(),
                task.getGuestTokenExpiresAt(),
                task.getCreatedAt(),
                task.getStartedAt(),
                task.getCompletedAt(),
                task.getProductPlacement() == null ? null : task.getProductPlacement().getPlacementNumber(),
                task.getProductShipment() == null ? null : task.getProductShipment().getShipmentNumber(),
                task.getVersion()
        );
    }
}
