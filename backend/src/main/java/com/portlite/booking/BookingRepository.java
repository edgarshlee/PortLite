package com.portlite.booking;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface BookingRepository extends JpaRepository<Booking, Long> {

	Optional<Booking> findByQuoteId(long quoteId);

	List<Booking> findByShipperIdOrderByIdDesc(long shipperId);

	List<Booking> findByStatusOrderByIdDesc(BookingStatus status);

	List<Booking> findAllByOrderByIdDesc();

}
