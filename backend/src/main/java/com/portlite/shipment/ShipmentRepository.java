package com.portlite.shipment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface ShipmentRepository extends JpaRepository<Shipment, Long> {

	Optional<Shipment> findByBookingId(long bookingId);

	List<Shipment> findByBookingIdIn(Collection<Long> bookingIds);

	List<Shipment> findByShipperIdOrderByIdDesc(long shipperId);

	List<Shipment> findAllByOrderByIdDesc();

}
