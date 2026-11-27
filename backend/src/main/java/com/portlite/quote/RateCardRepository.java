package com.portlite.quote;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface RateCardRepository extends JpaRepository<RateCard, Long> {

	@Query("""
			select r from RateCard r
			where r.pol = :pol and r.pod = :pod and r.mode = :mode
			  and r.validFrom <= :etd and r.validTo >= :etd
			""")
	List<RateCard> findValid(String pol, String pod, TransportMode mode, LocalDate etd);

}
