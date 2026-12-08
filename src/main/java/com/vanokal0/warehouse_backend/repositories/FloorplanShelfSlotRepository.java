package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.FloorplanShelfSlot;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import com.vanokal0.warehouse_backend.model.WarehouseMap;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FloorplanShelfSlotRepository extends JpaRepository<FloorplanShelfSlot, Integer> {
    @EntityGraph(attributePaths = {"shelf", "storagePlace"})
    List<FloorplanShelfSlot> findByShelf_WarehouseMapOrderByIdAsc(WarehouseMap warehouseMap);

    @EntityGraph(attributePaths = "shelf")
    Optional<FloorplanShelfSlot> findByStoragePlace(StoragePlace storagePlace);
}
