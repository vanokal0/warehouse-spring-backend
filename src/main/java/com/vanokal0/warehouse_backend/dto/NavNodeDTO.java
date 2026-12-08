package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class NavNodeDTO {
    String code;
    String type;
    Double x;
    Double y;
    String beaconId;
    String storagePlaceCode;
}
