package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Issues (or re-issues) guest access to a task. employeeId is the delegating, responsible WMS employee.
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SpotTaskGuestDelegateDTO {
    Integer employeeId;
    String guestName;
    // Optional; defaults to 30, max 240.
    Integer ttlMinutes;
}
