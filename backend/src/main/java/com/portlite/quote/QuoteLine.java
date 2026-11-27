package com.portlite.quote;

import java.math.BigDecimal;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** 견적 비용 항목. 발행 후 바뀌지 않는다. */
@Embeddable
record QuoteLine(String code, String containerType, String portCode, @Enumerated(EnumType.STRING) ChargeBasis basis,
		BigDecimal unitAmount, BigDecimal quantity, String currency, BigDecimal amount) {
}
