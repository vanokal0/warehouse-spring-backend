package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SpotTaskCompleteDTO {
    Integer employeeId;
    // Selected/scanned storage place; must be linked to a TARGET node of the task warehouse map.
    String storagePlaceCode;
}
