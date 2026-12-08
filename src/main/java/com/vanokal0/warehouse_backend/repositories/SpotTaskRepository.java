package com.vanokal0.warehouse_backend.repositories;

import com.vanokal0.warehouse_backend.model.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SpotTaskRepository extends JpaRepository<SpotTask, Integer>, JpaSpecificationExecutor<SpotTask> {
    @EntityGraph(attributePaths = {"warehouse", "orderProduct.order", "orderProduct.concreteProduct", "room",
            "storagePlace", "sourceStoredProduct", "lotBooking.parkingLot", "assignedEmployee", "productPlacement",
            "productShipment", "guestDelegatedBy"})
    List<SpotTask> findAll(Specification<SpotTask> spec, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SpotTask> findWithLockByGuestTokenHash(String guestTokenHash);

    Optional<SpotTask> findByGuestTokenHash(String guestTokenHash);

    Optional<SpotTask> findByTaskNumber(String taskNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SpotTask> findWithLockByTaskNumber(String taskNumber);

    boolean existsByTaskNumber(String taskNumber);

    boolean existsByAssignedEmployeeAndStatus(Employee employee, SpotTaskStatus status);

    @Query("""
            select coalesce(sum(t.quantity), 0) from SpotTask t
            where t.orderProduct = :orderProduct and t.taskType = :taskType and t.status in :statuses
            """)
    int sumQuantityByOrderProduct(@Param("orderProduct") OrderProduct orderProduct,
                                  @Param("taskType") SpotTaskType taskType,
                                  @Param("statuses") Collection<SpotTaskStatus> statuses);

    @Query("""
            select coalesce(sum(t.quantity), 0) from SpotTask t
            where t.sourceStoredProduct = :storedProduct and t.status in :statuses
            """)
    int sumQuantityBySourceStoredProduct(@Param("storedProduct") StoredProduct storedProduct,
                                         @Param("statuses") Collection<SpotTaskStatus> statuses);
}
