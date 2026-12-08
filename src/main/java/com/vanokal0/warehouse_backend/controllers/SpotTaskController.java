package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.SpotTaskCompleteDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskCreateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestAccessDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestDelegateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskStartDTO;
import com.vanokal0.warehouse_backend.services.SpotTaskService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/spot-tasks")
public class SpotTaskController {
    private final SpotTaskService spotTaskService;

    @Autowired
    public SpotTaskController(SpotTaskService spotTaskService) {
        this.spotTaskService = spotTaskService;
    }

    @PostMapping
    public ResponseEntity<SpotTaskDTO> create(@RequestBody SpotTaskCreateDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(spotTaskService.create(dto));
    }

    @GetMapping
    public ResponseEntity<List<SpotTaskDTO>> list(@RequestParam(required = false) String warehouseNumber,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) String type,
                                                  @RequestParam(required = false) Integer employeeId) {
        return ResponseEntity.ok(spotTaskService.list(warehouseNumber, status, type, employeeId));
    }

    @GetMapping("/{taskNumber}")
    public ResponseEntity<SpotTaskDTO> get(@PathVariable String taskNumber) {
        return ResponseEntity.ok(spotTaskService.get(taskNumber));
    }

    @PostMapping("/{taskNumber}/start")
    public ResponseEntity<SpotTaskDTO> start(@PathVariable String taskNumber, @RequestBody(required = false) SpotTaskStartDTO dto) {
        return ResponseEntity.ok(spotTaskService.start(taskNumber, dto));
    }

    @PostMapping("/{taskNumber}/complete")
    public ResponseEntity<SpotTaskDTO> complete(@PathVariable String taskNumber,
                                                @RequestBody(required = false) SpotTaskCompleteDTO dto) {
        return ResponseEntity.ok(spotTaskService.complete(taskNumber, dto));
    }

    @PostMapping("/{taskNumber}/guest-access")
    public ResponseEntity<SpotTaskGuestAccessDTO> delegateToGuest(@PathVariable String taskNumber,
                                                                  @RequestBody(required = false) SpotTaskGuestDelegateDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(spotTaskService.delegateToGuest(taskNumber, dto));
    }

    @DeleteMapping("/{taskNumber}/guest-access")
    public ResponseEntity<SpotTaskDTO> revokeGuestAccess(@PathVariable String taskNumber,
                                                         @RequestParam(required = false) Integer employeeId) {
        return ResponseEntity.ok(spotTaskService.revokeGuestAccess(taskNumber, employeeId));
    }
}
