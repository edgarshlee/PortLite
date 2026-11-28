package com.portlite.shipment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ShipmentRepository extends JpaRepository<Shipment, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select shipment from Shipment shipment where shipment.id = :id")
	Optional<Shipment> findForUpdate(@Param("id") long id);

	Optional<Shipment> findByBookingId(long bookingId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select shipment from Shipment shipment where shipment.bookingId = :bookingId")
	Optional<Shipment> findByBookingIdForUpdate(@Param("bookingId") long bookingId);

	List<Shipment> findByBookingIdIn(Collection<Long> bookingIds);

	List<Shipment> findByShipperIdOrderByIdDesc(long shipperId);

	List<Shipment> findAllByOrderByIdDesc();

}
