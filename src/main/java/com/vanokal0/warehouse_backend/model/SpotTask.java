package com.vanokal0.warehouse_backend.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

// Mobile work item for a placement/shipment started from WMS. Completing a task creates the ProductPlacement (with its
// stock) or the ProductShipment (from the source stock) via the WMS services; creating/starting a task changes no stock.
@Getter
@Setter
@Entity
public class SpotTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "spot_task_id", nullable = false)
    private Integer id;

    @Column(name = "task_number", nullable = false, unique = true, length = 10)
    private String taskNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "task_type", nullable = false, length = 16)
    private SpotTaskType taskType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private SpotTaskStatus status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_product_id", nullable = false)
    private OrderProduct orderProduct;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    // PLACEMENT: NULL until completion (operator selects the place); SHIPMENT: room of the source stock.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id")
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "storage_place_id")
    private StoragePlace storagePlace;

    // SHIPMENT only.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_stored_product_id")
    private StoredProduct sourceStoredProduct;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lot_booking_id")
    private LotBooking lotBooking;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_employee_id")
    private Employee assignedEmployee;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    // PLACEMENT: placement created on completion (NULL if it was later deleted via legacy WMS).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_placement_id", unique = true)
    private ProductPlacement productPlacement;

    // SHIPMENT: shipment created on completion (NULL if it was later deleted via legacy WMS).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_shipment_id", unique = true)
    private ProductShipment productShipment;

    // Guest (QR) delegation: the guest executes the task instead of an employee (assignedEmployee stays NULL).
    @Column(name = "guest_name", length = 100)
    private String guestName;

    // Responsible WMS employee who issued the guest access; recorded on the created placement/shipment.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "guest_delegated_by_employee_id")
    private Employee guestDelegatedBy;

    @Column(name = "guest_delegated_at")
    private Instant guestDelegatedAt;

    // SHA-256 (hex) of the access token; the plaintext token is never stored.
    @Column(name = "guest_token_hash", unique = true, length = 64)
    private String guestTokenHash;

    @Column(name = "guest_token_expires_at")
    private Instant guestTokenExpiresAt;

    @Column(name = "guest_token_revoked_at")
    private Instant guestTokenRevokedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;
}
