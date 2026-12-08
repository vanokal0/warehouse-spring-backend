package com.vanokal0.warehouse_backend.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
public class WarehouseMap {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "warehouse_map_id", nullable = false)
    private Integer id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false, unique = true)
    private Warehouse warehouse;

    @Column(name = "width", nullable = false)
    private Double width;

    @Column(name = "height", nullable = false)
    private Double height;

    // Incremented on every save; clients send it back to detect concurrent edits.
    @Column(name = "version", nullable = false)
    private Integer version = 0;

    // Floorplan grid (see FloorTile); rows joined by '\n'.
    @Column(name = "floor_tiles", nullable = false, columnDefinition = "text")
    private String floorTiles;

    // Room layer: '.' or a FloorplanRoom key per cell, same shape as floorTiles.
    @Column(name = "floor_room_cells", nullable = false, columnDefinition = "text")
    private String floorRoomCells;

    @Column(name = "entrance_x", nullable = false)
    private Integer entranceX;

    @Column(name = "entrance_y", nullable = false)
    private Integer entranceY;
}
