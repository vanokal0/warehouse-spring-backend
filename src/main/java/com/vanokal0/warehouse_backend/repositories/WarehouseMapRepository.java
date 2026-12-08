package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.Warehouse;
import com.vanokal0.warehouse_backend.model.WarehouseMap;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WarehouseMapRepository extends JpaRepository<WarehouseMap, Integer> {
    Optional<WarehouseMap> findByWarehouse(Warehouse warehouse);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<WarehouseMap> findWithLockByWarehouse(Warehouse warehouse);
}
