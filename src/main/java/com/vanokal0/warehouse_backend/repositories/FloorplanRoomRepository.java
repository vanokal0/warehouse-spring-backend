package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.FloorplanRoom;
import com.vanokal0.warehouse_backend.model.WarehouseMap;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FloorplanRoomRepository extends JpaRepository<FloorplanRoom, Integer> {
    @EntityGraph(attributePaths = "room")
    List<FloorplanRoom> findByWarehouseMapOrderByRoomKeyAsc(WarehouseMap warehouseMap);
}
