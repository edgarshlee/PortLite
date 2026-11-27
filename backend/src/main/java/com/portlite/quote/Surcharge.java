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
class Surcharge {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	String code;

	@Enumerated(EnumType.STRING)
	TransportMode mode;

	/** null이면 모든 컨테이너 타입 */
	String containerType;

	/** null이면 모든 항구(side도 null) */
	String portCode;

	@Enumerated(EnumType.STRING)
	ChargeSide side;

	@Enumerated(EnumType.STRING)
	ChargeBasis basis;

	BigDecimal amount;

	String currency;

	LocalDate validFrom;

	LocalDate validTo;

	protected Surcharge() {
	}

	Surcharge(String code, TransportMode mode, String containerType, String portCode, ChargeSide side,
			ChargeBasis basis, BigDecimal amount, String currency) {
		this.code = code;
		this.mode = mode;
		this.containerType = containerType;
		this.portCode = portCode;
		this.side = side;
		this.basis = basis;
		this.amount = amount;
		this.currency = currency;
	}

}
