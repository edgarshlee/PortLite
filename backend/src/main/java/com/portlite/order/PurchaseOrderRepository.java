package com.portlite.order;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select po from PurchaseOrder po where po.id = :id")
	Optional<PurchaseOrder> findForUpdate(@Param("id") long id);

	List<PurchaseOrder> findByShipperIdOrderByIdDesc(long shipperId);

	List<PurchaseOrder> findAllByOrderByIdDesc();

}
