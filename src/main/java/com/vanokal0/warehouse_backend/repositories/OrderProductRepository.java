package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.ConcreteProduct;
import com.vanokal0.warehouse_backend.model.Order;
import com.vanokal0.warehouse_backend.model.OrderProduct;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OrderProductRepository extends JpaRepository<OrderProduct, Integer> {
    List<OrderProduct> findOrderProductsByOrderId(Integer orderId);
    Optional<OrderProduct> findByConcreteProductAndOrder(ConcreteProduct concreteProduct, Order order);

    // Serializes SpotPointer task creation per order product (quantity allocation).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select op from OrderProduct op where op.id = :id")
    Optional<OrderProduct> findWithLockById(@Param("id") Integer id);
}
