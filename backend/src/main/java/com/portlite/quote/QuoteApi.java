package com.portlite.quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 다른 모듈(booking)이 쓰는 견적 공개 API. */
@Service
public class QuoteApi {

	private final QuoteRepository quotes;

	QuoteApi(QuoteRepository quotes) {
		this.quotes = quotes;
	}

	/** 화주 본인의 견적을 수락한다. 호출자의 트랜잭션에 참여한다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public QuoteSnapshot accept(CurrentUser shipper, long quoteId) {
		Quote quote = quotes.findById(quoteId)
			.filter(q -> q.shipperId == shipper.id())
			.orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "QUOTE_NOT_FOUND", "견적을 찾을 수 없습니다."));
		quote.accept(Instant.now());
		return QuoteSnapshot.from(quote);
	}

	@Transactional(readOnly = true)
	public QuoteSnapshot snapshot(long quoteId) {
		return quotes.findById(quoteId).map(QuoteSnapshot::from).orElseThrow();
	}

	@Transactional(readOnly = true)
	public Map<Long, QuoteSnapshot> snapshots(Collection<Long> quoteIds) {
		return quotes.findAllById(quoteIds).stream()
			.map(QuoteSnapshot::from)
			.collect(Collectors.toMap(QuoteSnapshot::id, Function.identity()));
	}

	/** 수락 시점의 견적. 견적은 발행 후 바뀌지 않으므로 언제 조회해도 같다. */
	public record QuoteSnapshot(long id, long shipperId, String pol, String pod, TransportMode mode,
			List<QuoteContainer> containers, BigDecimal cbm, BigDecimal weightKg, LocalDate etd, int transitDays) {

		static QuoteSnapshot from(Quote q) {
			return new QuoteSnapshot(q.id, q.shipperId, q.pol, q.pod, q.mode, List.copyOf(q.containers), q.cbm,
					q.weightKg, q.etd, q.transitDays);
		}

	}

}
