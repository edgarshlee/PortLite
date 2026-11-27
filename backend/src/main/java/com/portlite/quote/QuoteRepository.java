package com.portlite.quote;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface QuoteRepository extends JpaRepository<Quote, Long> {

	List<Quote> findByShipperIdOrderByIdDesc(long shipperId);

	List<Quote> findAllByOrderByIdDesc();

}
