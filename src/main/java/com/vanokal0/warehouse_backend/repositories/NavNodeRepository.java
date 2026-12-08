package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.NavNode;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import com.vanokal0.warehouse_backend.model.WarehouseMap;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface NavNodeRepository extends JpaRepository<NavNode, Integer> {
    List<NavNode> findByWarehouseMapOrderByIdAsc(WarehouseMap warehouseMap);

    Optional<NavNode> findByStoragePlace(StoragePlace storagePlace);

    List<NavNode> findByStoragePlaceIn(Collection<StoragePlace> storagePlaces);

    boolean existsByStoragePlace(StoragePlace storagePlace);
}
