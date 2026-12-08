package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.model.FloorTile;
import com.vanokal0.warehouse_backend.model.WarehouseMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Parsed floorplan grid: tile layer + room layer, addressed by integer cell (x = column, y = row, origin top-left).
 * Cell (x, y) covers map coordinates [x, x+1) x [y, y+1). Shelf footprints are not part of the grid.
 */
public final class FloorplanGrid {
    public static final char NO_ROOM = '.';
    private static final String ROW_SEPARATOR = "\n";

    private final int width;
    private final int height;
    private final FloorTile[][] tiles;
    private final char[][] roomKeys;

    private FloorplanGrid(int width, int height, FloorTile[][] tiles, char[][] roomKeys) {
        this.width = width;
        this.height = height;
        this.tiles = tiles;
        this.roomKeys = roomKeys;
    }

    /**
     * Parses request layers; {@code roomRows == null} means "no rooms". Throws IllegalArgumentException on shape or
     * symbol errors. Room keys are only checked syntactically here.
     */
    public static FloorplanGrid parse(int width, int height, List<String> tileRows, List<String> roomRows) {
        checkShape("tiles", tileRows, width, height);
        if (roomRows != null) {
            checkShape("roomCells", roomRows, width, height);
        }
        FloorTile[][] tiles = new FloorTile[height][width];
        char[][] rooms = new char[height][width];
        for (int y = 0; y < height; y++) {
            String row = tileRows.get(y);
            for (int x = 0; x < width; x++) {
                char symbol = row.charAt(x);
                final int cx = x;
                final int cy = y;
                tiles[y][x] = FloorTile.fromSymbol(symbol).orElseThrow(() -> new IllegalArgumentException(
                        "Unknown tile '" + symbol + "' at (" + cx + ", " + cy + "); allowed: . F C W I D."));
                char key = roomRows == null ? NO_ROOM : roomRows.get(y).charAt(x);
                if (key != NO_ROOM && !isRoomKey(key)) {
                    throw new IllegalArgumentException("Invalid room cell '" + key + "' at (" + x + ", " + y
                            + "); use '.' or a room key (letter or digit).");
                }
                rooms[y][x] = key;
            }
        }
        return new FloorplanGrid(width, height, tiles, rooms);
    }

    public static FloorplanGrid fromMap(WarehouseMap map) {
        return parse(map.getWidth().intValue(), map.getHeight().intValue(),
                split(map.getFloorTiles()), split(map.getFloorRoomCells()));
    }

    public static List<String> split(String layer) {
        return layer == null ? null : new ArrayList<>(Arrays.asList(layer.split(ROW_SEPARATOR, -1)));
    }

    public static boolean isRoomKey(char key) {
        return (key >= 'A' && key <= 'Z') || (key >= 'a' && key <= 'z') || (key >= '0' && key <= '9');
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean inBounds(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    // VOID outside the grid.
    public FloorTile tileAt(int x, int y) {
        return inBounds(x, y) ? tiles[y][x] : FloorTile.VOID;
    }

    public char roomKeyAt(int x, int y) {
        return inBounds(x, y) ? roomKeys[y][x] : NO_ROOM;
    }

    public boolean isWalkable(int x, int y) {
        return tileAt(x, y).isWalkable();
    }

    public String encodeTiles() {
        StringBuilder sb = new StringBuilder(height * (width + 1));
        for (int y = 0; y < height; y++) {
            if (y > 0) {
                sb.append(ROW_SEPARATOR);
            }
            for (int x = 0; x < width; x++) {
                sb.append(tiles[y][x].symbol());
            }
        }
        return sb.toString();
    }

    public String encodeRoomCells() {
        StringBuilder sb = new StringBuilder(height * (width + 1));
        for (int y = 0; y < height; y++) {
            if (y > 0) {
                sb.append(ROW_SEPARATOR);
            }
            sb.append(roomKeys[y]);
        }
        return sb.toString();
    }

    /**
     * Structural rules: exterior walls form the building outline (border the outside), interior walls and
     * floor/corridor cells do not touch the outside, and every door sits between blocking cells and connects
     * passable cells on the opposite sides. "Outside" = void or beyond the grid; orthogonal neighbours only.
     */
    public void validateStructure() {
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                FloorTile tile = tiles[y][x];
                switch (tile) {
                    case EXTERIOR_WALL -> {
                        if (!touchesOutside(x, y)) {
                            throw cellError("Exterior wall (W)", x, y,
                                    "must border the outside (map edge or void); use an interior wall (I)");
                        }
                    }
                    case INTERIOR_WALL -> {
                        if (touchesOutside(x, y)) {
                            throw cellError("Interior wall (I)", x, y, "borders the outside; use an exterior wall (W)");
                        }
                    }
                    case FLOOR, CORRIDOR -> {
                        if (touchesOutside(x, y)) {
                            throw cellError("Walkable tile", x, y,
                                    "borders the outside; enclose the building with exterior walls (W) or doors (D)");
                        }
                    }
                    case DOOR -> {
                        if (!isPassage(x, y, 1, 0) && !isPassage(x, y, 0, 1)) {
                            throw cellError("Door (D)", x, y,
                                    "must sit between walls/doors and connect passable cells on opposite sides");
                        }
                    }
                    case VOID -> {
                    }
                }
            }
        }
    }

    private boolean isOutside(int x, int y) {
        return tileAt(x, y) == FloorTile.VOID;
    }

    private boolean touchesOutside(int x, int y) {
        return isOutside(x - 1, y) || isOutside(x + 1, y) || isOutside(x, y - 1) || isOutside(x, y + 1);
    }

    // Passage along (dx, dy): both ends passable (walkable or outside, not both outside), both flanks blocking.
    private boolean isPassage(int x, int y, int dx, int dy) {
        int ax = x - dx, ay = y - dy, bx = x + dx, by = y + dy;
        int lx = x - dy, ly = y - dx, rx = x + dy, ry = y + dx;
        boolean endsPassable = isPassable(ax, ay) && isPassable(bx, by) && !(isOutside(ax, ay) && isOutside(bx, by));
        return endsPassable && isBlocking(lx, ly) && isBlocking(rx, ry);
    }

    private boolean isPassable(int x, int y) {
        return isOutside(x, y) || isWalkable(x, y);
    }

    private boolean isBlocking(int x, int y) {
        FloorTile tile = tileAt(x, y);
        return inBounds(x, y) && (tile.isWall() || tile == FloorTile.DOOR);
    }

    private static IllegalArgumentException cellError(String what, int x, int y, String problem) {
        return new IllegalArgumentException(what + " at (" + x + ", " + y + ") " + problem + ".");
    }

    private static void checkShape(String layer, List<String> rows, int width, int height) {
        if (rows == null || rows.size() != height) {
            throw new IllegalArgumentException("Floorplan " + layer + " must have exactly " + height + " rows.");
        }
        for (int y = 0; y < height; y++) {
            String row = rows.get(y);
            if (row == null || row.length() != width) {
                throw new IllegalArgumentException("Floorplan " + layer + " row " + y + " must have exactly "
                        + width + " cells.");
            }
        }
    }
}
