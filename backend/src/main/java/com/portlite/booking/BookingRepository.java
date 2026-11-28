package com.portlite.booking;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface BookingRepository extends JpaRepository<Booking, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select booking from Booking booking where booking.id = :id")
	Optional<Booking> findForUpdate(@Param("id") long id);

	Optional<Booking> findByQuoteId(long quoteId);

	List<Booking> findByShipperIdOrderByIdDesc(long shipperId);

	List<Booking> findByStatusOrderByIdDesc(BookingStatus status);

	List<Booking> findAllByOrderByIdDesc();

}
