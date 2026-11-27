package com.portlite.quote;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface SurchargeRepository extends JpaRepository<Surcharge, Long> {

	@Query("""
			select s from Surcharge s
			where s.mode = :mode and s.validFrom <= :etd and s.validTo >= :etd
			""")
	List<Surcharge> findValid(TransportMode mode, LocalDate etd);

}
