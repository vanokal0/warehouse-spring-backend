package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.model.FloorplanShelf;

import java.util.*;

/**
 * Obstacle-aware pathfinding on a floorplan grid: four-directional moves between passable cells (walkable F/C/D tiles
 * not covered by a shelf footprint). Walls, void/outside cells and shelves are obstacles. Every move costs one map
 * unit; among the shortest paths the one with the fewest turns is chosen (deterministic tie-break by cell order).
 */
final class FloorplanRouter {
    // Right, down, left, up; NO_DIRECTION marks a start state.
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};
    private static final int NO_DIRECTION = 4;
    private static final int STATES_PER_CELL = 5;

    private final int width;
    private final int height;
    private final boolean[][] passable;

    record Cell(int x, int y) {
    }

    private FloorplanRouter(int width, int height, boolean[][] passable) {
        this.width = width;
        this.height = height;
        this.passable = passable;
    }

    static FloorplanRouter of(FloorplanGrid grid, Collection<FloorplanShelf> shelves) {
        boolean[][] passable = new boolean[grid.height()][grid.width()];
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                passable[y][x] = grid.isWalkable(x, y);
            }
        }
        for (FloorplanShelf shelf : shelves) {
            for (int y = shelf.getY(); y < shelf.getY() + shelf.getHeight(); y++) {
                for (int x = shelf.getX(); x < shelf.getX() + shelf.getWidth(); x++) {
                    if (grid.inBounds(x, y)) {
                        passable[y][x] = false;
                    }
                }
            }
        }
        return new FloorplanRouter(grid.width(), grid.height(), passable);
    }

    boolean isPassable(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height && passable[y][x];
    }

    // Passable orthogonal neighbours of a (shelf) cell, in right/down/left/up order.
    List<Cell> accessCells(int x, int y) {
        List<Cell> cells = new ArrayList<>();
        for (int d = 0; d < DX.length; d++) {
            if (isPassable(x + DX[d], y + DY[d])) {
                cells.add(new Cell(x + DX[d], y + DY[d]));
            }
        }
        return cells;
    }

    /**
     * Shortest path from any start cell to any goal cell (both inclusive); empty when no goal is reachable.
     * Impassable starts/goals are ignored.
     */
    List<Cell> shortestPath(Collection<Cell> starts, Collection<Cell> goals) {
        int cellCount = width * height;
        boolean[] goal = new boolean[cellCount];
        for (Cell cell : goals) {
            if (isPassable(cell.x(), cell.y())) {
                goal[index(cell.x(), cell.y())] = true;
            }
        }
        // Lexicographic (steps, turns): a turn never outweighs a step because turns <= steps < cellCount.
        long stepCost = cellCount + 1L;
        long[] dist = new long[cellCount * STATES_PER_CELL];
        int[] previous = new int[cellCount * STATES_PER_CELL];
        Arrays.fill(dist, Long.MAX_VALUE);
        Arrays.fill(previous, -1);
        PriorityQueue<long[]> queue = new PriorityQueue<>(
                Comparator.<long[]>comparingLong(e -> e[0]).thenComparingLong(e -> e[1]));
        for (Cell cell : starts) {
            if (isPassable(cell.x(), cell.y())) {
                int state = index(cell.x(), cell.y()) * STATES_PER_CELL + NO_DIRECTION;
                if (dist[state] != 0) {
                    dist[state] = 0;
                    queue.add(new long[]{0, state});
                }
            }
        }

        while (!queue.isEmpty()) {
            long[] entry = queue.poll();
            long cost = entry[0];
            int state = (int) entry[1];
            if (cost != dist[state]) {
                continue;
            }
            int cellIndex = state / STATES_PER_CELL;
            int direction = state % STATES_PER_CELL;
            if (goal[cellIndex]) {
                return reconstruct(previous, state);
            }
            int x = cellIndex % width;
            int y = cellIndex / width;
            for (int d = 0; d < DX.length; d++) {
                int nx = x + DX[d];
                int ny = y + DY[d];
                if (!isPassable(nx, ny)) {
                    continue;
                }
                boolean turn = direction != NO_DIRECTION && direction != d;
                long candidate = cost + stepCost + (turn ? 1 : 0);
                int next = index(nx, ny) * STATES_PER_CELL + d;
                if (candidate < dist[next]) {
                    dist[next] = candidate;
                    previous[next] = state;
                    queue.add(new long[]{candidate, next});
                }
            }
        }
        return List.of();
    }

    // Indices of the start, every turning point and the end of a cell path (polyline vertices).
    static List<Integer> turningPoints(List<Cell> cells) {
        List<Integer> indices = new ArrayList<>();
        if (cells.isEmpty()) {
            return indices;
        }
        indices.add(0);
        for (int i = 1; i < cells.size() - 1; i++) {
            Cell a = cells.get(i - 1);
            Cell b = cells.get(i);
            Cell c = cells.get(i + 1);
            if (b.x() - a.x() != c.x() - b.x() || b.y() - a.y() != c.y() - b.y()) {
                indices.add(i);
            }
        }
        if (cells.size() > 1) {
            indices.add(cells.size() - 1);
        }
        return indices;
    }

    private List<Cell> reconstruct(int[] previous, int endState) {
        LinkedList<Cell> cells = new LinkedList<>();
        for (int state = endState; state != -1; state = previous[state]) {
            int cellIndex = state / STATES_PER_CELL;
            cells.addFirst(new Cell(cellIndex % width, cellIndex / width));
        }
        return cells;
    }

    private int index(int x, int y) {
        return y * width + x;
    }
}
