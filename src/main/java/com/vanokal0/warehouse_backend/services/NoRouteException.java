package com.vanokal0.warehouse_backend.services;

import lombok.Getter;

// Both endpoints exist, but no route can be built between them (422 "No route" with a machine-readable reason).
@Getter
public class NoRouteException extends RuntimeException {
    public enum Reason {
        // The TARGET beacon has no storage place.
        TARGET_NOT_LINKED,
        // The storage place is not positioned on a shelf of this floorplan.
        STORAGE_PLACE_NOT_ON_SHELF,
        // No walkable, shelf-free cell is orthogonally adjacent to the storage place.
        DESTINATION_NOT_ACCESSIBLE,
        // The start (entrance or 'from' beacon) is not on a walkable, shelf-free cell.
        INVALID_START,
        // Walls/shelves separate the start from every access cell of the destination.
        UNREACHABLE
    }

    private final String fromNodeCode;
    private final String toNodeCode;
    private final Reason reason;
    private final String storagePlaceCode;

    public NoRouteException(String message, String fromNodeCode, String toNodeCode, Reason reason,
                            String storagePlaceCode) {
        super(message);
        this.fromNodeCode = fromNodeCode;
        this.toNodeCode = toNodeCode;
        this.reason = reason;
        this.storagePlaceCode = storagePlaceCode;
    }
}
