package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.RouteDTO;
import com.vanokal0.warehouse_backend.services.WarehouseRouteService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/warehouses/{number}/route")
public class WarehouseRouteController {
    private final WarehouseRouteService warehouseRouteService;

    @Autowired
    public WarehouseRouteController(WarehouseRouteService warehouseRouteService) {
        this.warehouseRouteService = warehouseRouteService;
    }

    // Params are optional here so that missing values are reported by the service as a ProblemDetail 400.
    @GetMapping
    public ResponseEntity<RouteDTO> getRoute(@PathVariable String number,
                                             @RequestParam(required = false) String from,
                                             @RequestParam(required = false) String to) {
        return ResponseEntity.ok(warehouseRouteService.findRoute(number, from, to));
    }
}
