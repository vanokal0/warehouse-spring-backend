package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.Room;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import com.vanokal0.warehouse_backend.model.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface StoragePlaceRepository extends JpaRepository<StoragePlace, Integer> {
    Optional<StoragePlace> findByCode(String code);

    boolean existsByCode(String code);

    List<StoragePlace> findByRoomAndIsActiveTrueOrderByCodeAsc(Room room);

    List<StoragePlace> findByRoom_WarehouseAndIsActiveTrueAndRoom_IsActiveTrueOrderByCodeAsc(Warehouse warehouse);
}
