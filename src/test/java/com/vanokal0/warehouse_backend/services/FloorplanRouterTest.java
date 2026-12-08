package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.model.FloorplanShelf;
import com.vanokal0.warehouse_backend.services.FloorplanRouter.Cell;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FloorplanRouterTest {

    private static FloorplanRouter router(List<FloorplanShelf> shelves, String... rows) {
        FloorplanGrid grid = FloorplanGrid.parse(rows[0].length(), rows.length, List.of(rows), null);
        return FloorplanRouter.of(grid, shelves);
    }

    private static FloorplanShelf shelf(int x, int y, int width, int height) {
        FloorplanShelf shelf = new FloorplanShelf();
        shelf.setX(x);
        shelf.setY(y);
        shelf.setWidth(width);
        shelf.setHeight(height);
        return shelf;
    }

    private static Cell c(int x, int y) {
        return new Cell(x, y);
    }

    // Every consecutive pair is one orthogonal step and every cell is passable.
    private static void assertContinuousAndPassable(FloorplanRouter router, List<Cell> path) {
        for (int i = 0; i < path.size(); i++) {
            Cell cell = path.get(i);
            assertThat(router.isPassable(cell.x(), cell.y())).as("passable %s", cell).isTrue();
            if (i > 0) {
                Cell prev = path.get(i - 1);
                assertThat(Math.abs(cell.x() - prev.x()) + Math.abs(cell.y() - prev.y())).as("step to %s", cell)
                        .isEqualTo(1);
            }
        }
    }

    @Test
    void corridor_straightLine_isShortestWithOnlyEndpointsAsVertices() {
        FloorplanRouter router = router(List.of(),
                "WWWWWWW",
                "DCCCCCW",
                "WWWWWWW");

        List<Cell> path = router.shortestPath(List.of(c(0, 1)), List.of(c(5, 1)));

        assertThat(path).hasSize(6).startsWith(c(0, 1)).endsWith(c(5, 1));
        assertContinuousAndPassable(router, path);
        assertThat(FloorplanRouter.turningPoints(path)).containsExactly(0, 5);
    }

    @Test
    void walls_areObstacles_routeGoesThroughDoor() {
        FloorplanRouter router = router(List.of(),
                "WWWWWWW",
                "WFFIFFW",
                "WFFIFFW",
                "WFFDFFW",
                "WWWWWWW");

        List<Cell> path = router.shortestPath(List.of(c(1, 1)), List.of(c(5, 1)));

        assertContinuousAndPassable(router, path);
        assertThat(path).contains(c(3, 3)).doesNotContain(c(3, 1), c(3, 2));
        // 2 down + 4 across + 2 up.
        assertThat(path).hasSize(9);
    }

    @Test
    void interiorWallWithoutDoor_makesDestinationUnreachable() {
        FloorplanRouter router = router(List.of(),
                "WWWWWWW",
                "WFFIFFW",
                "WFFIFFW",
                "WWWWWWW");

        assertThat(router.shortestPath(List.of(c(1, 1)), List.of(c(5, 2)))).isEmpty();
    }

    @Test
    void voidAndOutOfBoundsCells_areNotPassable() {
        FloorplanRouter router = router(List.of(),
                "..WWW",
                "..DFW",
                "..WWW");

        assertThat(router.isPassable(0, 1)).isFalse();
        assertThat(router.isPassable(-1, 1)).isFalse();
        assertThat(router.isPassable(5, 1)).isFalse();
        assertThat(router.isPassable(2, 1)).isTrue();
        assertThat(router.shortestPath(List.of(c(0, 1)), List.of(c(3, 1)))).isEmpty();
    }

    @Test
    void shelves_areObstacles_routeGoesAroundFootprint() {
        // Shelf covers x 2..4 on row 2; straight line along row 2 would cross it.
        FloorplanRouter router = router(List.of(shelf(2, 2, 3, 1)),
                "WWWWWWW",
                "WFFFFFW",
                "WFFFFFW",
                "WFFFFFW",
                "WWWWWWW");

        List<Cell> path = router.shortestPath(List.of(c(1, 2)), List.of(c(5, 2)));

        assertContinuousAndPassable(router, path);
        assertThat(path).doesNotContain(c(2, 2), c(3, 2), c(4, 2));
        // 1 detour step + 4 across + 1 back.
        assertThat(path).hasSize(7);
    }

    @Test
    void accessCells_areWalkableShelfFreeOrthogonalNeighbours() {
        FloorplanRouter router = router(List.of(shelf(1, 1, 3, 1)),
                "WWWWWW",
                "WFFFFW",
                "WFFFFW",
                "WWWWWW");

        // Left: wall, right: same shelf, up: wall, down: floor.
        assertThat(router.accessCells(1, 1)).containsExactly(c(1, 2));
        // Right end of the shelf: right floor + down floor.
        assertThat(router.accessCells(3, 1)).containsExactly(c(4, 1), c(3, 2));
    }

    @Test
    void enclosedSlot_hasNoAccessCells() {
        FloorplanRouter router = router(List.of(shelf(1, 1, 3, 2)),
                "WWWWW",
                "WFFFW",
                "WFFFW",
                "WWWWW");

        assertThat(router.accessCells(2, 1)).isEmpty();
    }

    @Test
    void multipleGoals_nearestIsChosen_andStartOnGoalGivesSingleCell() {
        FloorplanRouter router = router(List.of(),
                "WWWWWWWW",
                "WFFFFFFW",
                "WWWWWWWW");

        assertThat(router.shortestPath(List.of(c(1, 1)), List.of(c(6, 1), c(3, 1)))).endsWith(c(3, 1)).hasSize(3);
        assertThat(router.shortestPath(List.of(c(2, 1)), List.of(c(2, 1)))).containsExactly(c(2, 1));
    }

    @Test
    void amongShortestPaths_fewestTurnsWins() {
        FloorplanRouter router = router(List.of(),
                "WWWWWWW",
                "WFFFFFW",
                "WFFFFFW",
                "WFFFFFW",
                "WWWWWWW");

        List<Cell> path = router.shortestPath(List.of(c(1, 1)), List.of(c(5, 3)));

        assertThat(path).hasSize(7);
        assertThat(FloorplanRouter.turningPoints(path)).hasSize(3);
    }
}
