package com.apni.dukaan.repository;

import com.apni.dukaan.entity.CustomerOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {

    @EntityGraph(attributePaths = {"items", "items.product"})
    Optional<CustomerOrder> findWithItemsByIdAndUser_Id(Long id, Long userId);

    Page<CustomerOrder> findByUser_Id(Long userId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CustomerOrder> findForCancellationByIdAndUser_Id(Long id, Long userId);
}
