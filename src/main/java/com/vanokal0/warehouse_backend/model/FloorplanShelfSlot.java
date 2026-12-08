package com.vanokal0.warehouse_backend.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

// Position of a storage place on a shelf: a cell of the shelf footprint plus a level.
@Getter
@Setter
@Entity
public class FloorplanShelfSlot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "floorplan_shelf_slot_id", nullable = false)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "floorplan_shelf_id", nullable = false)
    private FloorplanShelf shelf;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storage_place_id", nullable = false, unique = true)
    private StoragePlace storagePlace;

    @Column(name = "x", nullable = false)
    private Integer x;

    @Column(name = "y", nullable = false)
    private Integer y;

    @Column(name = "shelf_level", nullable = false)
    private Integer shelfLevel = 0;
}
