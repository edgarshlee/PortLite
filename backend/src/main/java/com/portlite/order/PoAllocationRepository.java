package com.portlite.order;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PoAllocationRepository extends JpaRepository<PoAllocation, PoAllocation.Key> {

	List<PoAllocation> findByPoLineIdInOrderByBookingId(Collection<Long> poLineIds);

	List<PoAllocation> findByBookingId(long bookingId);

	boolean existsByPoLineIdIn(Collection<Long> poLineIds);

	/** 다른 부킹에 이미 배정된 라인별 수량 합 */
	@Query("""
			select new com.portlite.order.PoAllocationRepository$LineTotal(a.poLineId, sum(a.quantity))
			from PoAllocation a where a.poLineId in :lineIds and a.bookingId <> :bookingId group by a.poLineId""")
	List<LineTotal> sumByLineExcludingBooking(@Param("lineIds") Collection<Long> lineIds,
			@Param("bookingId") long bookingId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from PoAllocation a where a.bookingId = :bookingId")
	int deleteByBookingId(@Param("bookingId") long bookingId);

	record LineTotal(long poLineId, long quantity) {
	}

}
