package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.model.SpotTaskStatus;
import lombok.Getter;

// Guest access token that expired or was invalidated by task completion (mapped to 410).
@Getter
public class GuestAccessExpiredException extends RuntimeException {
    private final String taskNumber;
    private final SpotTaskStatus taskStatus;

    public GuestAccessExpiredException(String message, String taskNumber, SpotTaskStatus taskStatus) {
        super(message);
        this.taskNumber = taskNumber;
        this.taskStatus = taskStatus;
    }
}
