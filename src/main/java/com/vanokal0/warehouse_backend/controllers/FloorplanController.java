package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.BeaconConfigDTO;
import com.vanokal0.warehouse_backend.dto.FloorplanDTO;
import com.vanokal0.warehouse_backend.services.FloorplanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/warehouses/{number}")
public class FloorplanController {
    private final FloorplanService floorplanService;

    @Autowired
    public FloorplanController(FloorplanService floorplanService) {
        this.floorplanService = floorplanService;
    }

    @GetMapping("/floorplan")
    public ResponseEntity<FloorplanDTO> getFloorplan(@PathVariable String number) {
        return ResponseEntity.ok(floorplanService.getFloorplan(number));
    }

    @PutMapping("/floorplan")
    public ResponseEntity<FloorplanDTO> saveFloorplan(@PathVariable String number, @RequestBody FloorplanDTO dto) {
        return ResponseEntity.ok(floorplanService.saveFloorplan(number, dto));
    }

    @GetMapping("/beacons")
    public ResponseEntity<BeaconConfigDTO> getBeacons(@PathVariable String number) {
        return ResponseEntity.ok(floorplanService.getBeacons(number));
    }

    @PutMapping("/beacons")
    public ResponseEntity<BeaconConfigDTO> saveBeacons(@PathVariable String number, @RequestBody BeaconConfigDTO dto) {
        return ResponseEntity.ok(floorplanService.saveBeacons(number, dto));
    }
}
