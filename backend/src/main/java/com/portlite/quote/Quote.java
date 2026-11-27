package com.portlite.quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Version;

import org.springframework.http.HttpStatus;

import com.portlite.common.BusinessException;
import com.portlite.quote.QuoteCalculator.Cargo;
import com.portlite.quote.QuoteCalculator.Priced;

/** 발행 후 운송 조건·비용 라인·유효기간은 바뀌지 않는다. 수락만 상태를 바꾼다. */
@Entity
class Quote {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	Long shipperId;

	String pol;

	String pod;

	@Enumerated(EnumType.STRING)
	TransportMode mode;

	BigDecimal cbm;

	BigDecimal weightKg;

	LocalDate etd;

	int transitDays;

	Instant validUntil;

	@Enumerated(EnumType.STRING)
	QuoteStatus status;

	Instant createdAt;

	Instant acceptedAt;

	@Version
	long version;

	@ElementCollection
	@CollectionTable(name = "quote_container", joinColumns = @JoinColumn(name = "quote_id"))
	@OrderColumn(name = "seq")
	List<QuoteContainer> containers = new ArrayList<>();

	@ElementCollection
	@CollectionTable(name = "quote_line", joinColumns = @JoinColumn(name = "quote_id"))
	@OrderColumn(name = "line_no")
	List<QuoteLine> lines = new ArrayList<>();

	protected Quote() {
	}

	static Quote issue(long shipperId, String pol, String pod, LocalDate etd, Cargo cargo, Priced priced,
			Instant now) {
		Quote quote = new Quote();
		quote.shipperId = shipperId;
		quote.pol = pol;
		quote.pod = pod;
		quote.mode = cargo.mode();
		quote.cbm = cargo.cbm();
		quote.weightKg = cargo.weightKg();
		quote.etd = etd;
		quote.transitDays = priced.transitDays();
		quote.validUntil = QuoteCalculator.validUntil(now, priced.rateValidTo());
		quote.status = QuoteStatus.ISSUED;
		quote.createdAt = now;
		cargo.containers().forEach((type, quantity) -> quote.containers.add(new QuoteContainer(type, quantity)));
		quote.lines.addAll(priced.lines());
		return quote;
	}

	/** 이미 수락한 견적은 그대로 둔다(멱등). 만료된 미수락 견적은 수락할 수 없다. */
	void accept(Instant now) {
		if (status == QuoteStatus.ACCEPTED) {
			return;
		}
		if (displayStatus(now) == QuoteStatus.EXPIRED) {
			throw new BusinessException(HttpStatus.CONFLICT, "QUOTE_EXPIRED", "유효기간이 지난 견적입니다.");
		}
		status = QuoteStatus.ACCEPTED;
		acceptedAt = now;
	}

	/** 만료는 저장하지 않고 조회 시각 기준으로 판정한다. */
	QuoteStatus displayStatus(Instant now) {
		return status == QuoteStatus.ISSUED && !now.isBefore(validUntil) ? QuoteStatus.EXPIRED : status;
	}

}
