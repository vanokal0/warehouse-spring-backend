package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.StoragePlaceDTO;
import com.vanokal0.warehouse_backend.services.StoragePlaceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class StoragePlaceController {
    private final StoragePlaceService storagePlaceService;

    @Autowired
    public StoragePlaceController(StoragePlaceService storagePlaceService) {
        this.storagePlaceService = storagePlaceService;
    }

    @GetMapping("/rooms/{roomNumber}/storage-places")
    public ResponseEntity<List<StoragePlaceDTO>> getByRoom(@PathVariable String roomNumber) {
        return ResponseEntity.ok(storagePlaceService.getByRoom(roomNumber));
    }

    @PostMapping("/rooms/{roomNumber}/storage-places")
    public ResponseEntity<StoragePlaceDTO> create(@PathVariable String roomNumber, @RequestBody StoragePlaceDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(storagePlaceService.create(roomNumber, dto));
    }

    // Scan lookup used by mobile clients.
    @GetMapping("/storage-places/{code}")
    public ResponseEntity<StoragePlaceDTO> getByCode(@PathVariable String code) {
        return ResponseEntity.ok(storagePlaceService.getByCode(code));
    }

    @DeleteMapping("/storage-places/{code}")
    public ResponseEntity<Void> archive(@PathVariable String code) {
        storagePlaceService.archive(code);
        return ResponseEntity.noContent().build();
    }
}
