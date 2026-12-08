package com.vanokal0.warehouse_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

// Returned once on delegation; the plaintext token cannot be retrieved again (only its hash is stored).
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SpotTaskGuestAccessDTO {
    String taskNumber;
    String guestName;
    Integer delegatedByEmployeeId;
    String accessToken;
    Instant expiresAt;
    // Suggested QR link path for a guest client; the token is in the fragment so it is not sent in requests/logs.
    String guestPath;
}
