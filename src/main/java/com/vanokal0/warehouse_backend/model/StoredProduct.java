package com.vanokal0.warehouse_backend.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
public class StoredProduct {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "stored_product_id", nullable = false)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "concrete_product_id")
    private ConcreteProduct concreteProduct;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(name = "product_quantity", nullable = false)
    private Integer productQuantity;

    // Exact location inside room; set by SpotPointer placement completion, NULL for legacy stock.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "storage_place_id")
    private StoragePlace storagePlace;

}