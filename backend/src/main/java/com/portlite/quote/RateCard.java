package com.portlite.quote;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
class RateCard {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	String pol;

	String pod;

	@Enumerated(EnumType.STRING)
	TransportMode mode;

	/** LCL이면 null */
	String containerType;

	@Enumerated(EnumType.STRING)
	ChargeBasis basis;

	BigDecimal amount;

	String currency;

	int transitDays;

	LocalDate validFrom;

	LocalDate validTo;

	protected RateCard() {
	}

	RateCard(String pol, String pod, TransportMode mode, String containerType, BigDecimal amount, String currency,
			int transitDays, LocalDate validFrom, LocalDate validTo) {
		this.pol = pol;
		this.pod = pod;
		this.mode = mode;
		this.containerType = containerType;
		this.basis = mode == TransportMode.FCL ? ChargeBasis.PER_CONTAINER : ChargeBasis.PER_WM;
		this.amount = amount;
		this.currency = currency;
		this.transitDays = transitDays;
		this.validFrom = validFrom;
		this.validTo = validTo;
	}

}
