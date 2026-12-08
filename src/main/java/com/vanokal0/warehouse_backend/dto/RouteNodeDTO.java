package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RouteNodeDTO {
    String code;
    String type;
    Double x;
    Double y;
    // Accumulated route cost (map units) from the start node up to this node.
    Double cost;
}
