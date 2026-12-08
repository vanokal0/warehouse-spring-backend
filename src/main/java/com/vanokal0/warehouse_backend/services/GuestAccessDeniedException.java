package com.vanokal0.warehouse_backend.services;

// Missing, unknown or foreign guest access token (mapped to 401).
public class GuestAccessDeniedException extends RuntimeException {
    public GuestAccessDeniedException(String message) {
        super(message);
    }
}
