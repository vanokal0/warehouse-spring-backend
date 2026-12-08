package com.vanokal0.warehouse_backend.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
public class NavNode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "nav_node_id", nullable = false)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_map_id", nullable = false)
    private WarehouseMap warehouseMap;

    @Column(name = "code", nullable = false, length = 32)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "node_type", nullable = false, length = 16)
    private NavNodeType nodeType;

    @Column(name = "x", nullable = false)
    private Double x;

    @Column(name = "y", nullable = false)
    private Double y;

    // Mock beacon identifier; no physical BLE/UWB integration.
    @Column(name = "beacon_id", length = 64)
    private String beaconId;

    // Only TARGET nodes may reference a storage place.
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "storage_place_id", unique = true)
    private StoragePlace storagePlace;
}
