package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestCompleteDTO;
import com.vanokal0.warehouse_backend.services.SpotTaskService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

// Guest (QR) execution of a delegated SpotTask. The access token is sent in a header, not in the URL.
@RestController
@RequestMapping("/api/guest/spot-tasks")
public class SpotTaskGuestController {
    public static final String TOKEN_HEADER = "X-Guest-Token";

    private final SpotTaskService spotTaskService;

    @Autowired
    public SpotTaskGuestController(SpotTaskService spotTaskService) {
        this.spotTaskService = spotTaskService;
    }

    @GetMapping("/{taskNumber}")
    public ResponseEntity<SpotTaskDTO> get(@PathVariable String taskNumber,
                                           @RequestHeader(name = TOKEN_HEADER, required = false) String token) {
        return noStore(spotTaskService.guestGet(taskNumber, token));
    }

    @PostMapping("/{taskNumber}/start")
    public ResponseEntity<SpotTaskDTO> start(@PathVariable String taskNumber,
                                             @RequestHeader(name = TOKEN_HEADER, required = false) String token) {
        return noStore(spotTaskService.guestStart(taskNumber, token));
    }

    @PostMapping("/{taskNumber}/complete")
    public ResponseEntity<SpotTaskDTO> complete(@PathVariable String taskNumber,
                                                @RequestHeader(name = TOKEN_HEADER, required = false) String token,
                                                @RequestBody(required = false) SpotTaskGuestCompleteDTO dto) {
        return noStore(spotTaskService.guestComplete(taskNumber, token, dto));
    }

    private static ResponseEntity<SpotTaskDTO> noStore(SpotTaskDTO body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
