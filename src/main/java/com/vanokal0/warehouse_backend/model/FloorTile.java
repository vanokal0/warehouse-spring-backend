package com.vanokal0.warehouse_backend.model;

import java.util.Optional;

/**
 * One floorplan grid cell, encoded as a single character in {@link WarehouseMap#getFloorTiles()}.
 * Shelves are separate objects placed on FLOOR cells; beacons are not tiles.
 */
public enum FloorTile {
    VOID('.', false, false),
    FLOOR('F', true, false),
    CORRIDOR('C', true, false),
    EXTERIOR_WALL('W', false, true),
    INTERIOR_WALL('I', false, true),
    DOOR('D', true, false);

    private final char symbol;
    private final boolean walkable;
    private final boolean wall;

    FloorTile(char symbol, boolean walkable, boolean wall) {
        this.symbol = symbol;
        this.walkable = walkable;
        this.wall = wall;
    }

    public char symbol() {
        return symbol;
    }

    public boolean isWalkable() {
        return walkable;
    }

    public boolean isWall() {
        return wall;
    }

    public static Optional<FloorTile> fromSymbol(char symbol) {
        for (FloorTile tile : values()) {
            if (tile.symbol == symbol) {
                return Optional.of(tile);
            }
        }
        return Optional.empty();
    }
}
