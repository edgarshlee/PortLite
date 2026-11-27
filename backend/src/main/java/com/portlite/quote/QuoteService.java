package com.portlite.quote;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.quote.QuoteCalculator.Cargo;
import com.portlite.quote.QuoteCalculator.Priced;
import com.portlite.quote.QuoteController.ContainerRequest;
import com.portlite.quote.QuoteController.CreateQuoteRequest;
import com.portlite.quote.QuoteController.QuoteResponse;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class QuoteService {

	private final QuoteRepository quotes;

	private final PortRepository ports;

	private final RateCardRepository rateCards;

	private final SurchargeRepository surcharges;

	QuoteService(QuoteRepository quotes, PortRepository ports, RateCardRepository rateCards,
			SurchargeRepository surcharges) {
		this.quotes = quotes;
		this.ports = ports;
		this.rateCards = rateCards;
		this.surcharges = surcharges;
	}

	@Transactional
	QuoteResponse issue(CurrentUser shipper, CreateQuoteRequest request) {
		if (request.pol().equals(request.pod())) {
			throw badRequest("INVALID_ROUTE", "출발항과 도착항이 같습니다.");
		}
		for (String port : List.of(request.pol(), request.pod())) {
			if (!ports.existsById(port)) {
				throw badRequest("UNKNOWN_PORT", "등록되지 않은 항구입니다: " + port);
			}
		}
		if (!request.etd().isAfter(LocalDate.now(ZoneOffset.UTC))) {
			throw badRequest("INVALID_ETD", "희망 출항일은 견적일 다음 날 이후여야 합니다.");
		}
		Cargo cargo = toCargo(request);
		Priced priced = QuoteCalculator.price(request.pol(), request.pod(), cargo,
				rateCards.findValid(request.pol(), request.pod(), cargo.mode(), request.etd()),
				surcharges.findValid(cargo.mode(), request.etd()));
		Instant now = Instant.now();
		Quote quote = quotes.save(Quote.issue(shipper.id(), request.pol(), request.pod(), request.etd(), cargo, priced, now));
		return QuoteResponse.from(quote, now);
	}

	@Transactional(readOnly = true)
	QuoteResponse get(CurrentUser user, long id) {
		return quotes.findById(id)
			.filter(quote -> user.canView(quote.shipperId))
			.map(quote -> QuoteResponse.from(quote, Instant.now()))
			// 다른 화주의 견적은 존재 여부를 드러내지 않는다
			.orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "QUOTE_NOT_FOUND", "견적을 찾을 수 없습니다."));
	}

	// shortcut: 페이지 없이 전체를 반환, 데이터가 많아지면 Pageable 적용
	@Transactional(readOnly = true)
	List<QuoteResponse> list(CurrentUser user) {
		Instant now = Instant.now();
		List<Quote> found = user.isOperator() ? quotes.findAllByOrderByIdDesc()
				: quotes.findByShipperIdOrderByIdDesc(user.id());
		return found.stream().map(quote -> QuoteResponse.from(quote, now)).toList();
	}

	private static Cargo toCargo(CreateQuoteRequest request) {
		List<ContainerRequest> containers = request.containers() == null ? List.of() : request.containers();
		if (request.mode() == TransportMode.FCL) {
			if (containers.isEmpty()) {
				throw badRequest("INVALID_CARGO", "FCL 견적은 컨테이너를 1개 이상 지정해야 합니다.");
			}
			if (request.cbm() != null || request.weightKg() != null) {
				throw badRequest("INVALID_CARGO", "FCL 견적에는 CBM·중량을 지정하지 않습니다.");
			}
			Map<String, Integer> byType = new LinkedHashMap<>();
			for (ContainerRequest container : containers) {
				if (byType.putIfAbsent(container.containerType(), container.quantity()) != null) {
					throw badRequest("INVALID_CARGO", "컨테이너 타입이 중복되었습니다: " + container.containerType());
				}
			}
			return new Cargo(TransportMode.FCL, byType, null, null);
		}
		if (!containers.isEmpty()) {
			throw badRequest("INVALID_CARGO", "LCL 견적에는 컨테이너를 지정하지 않습니다.");
		}
		if (request.cbm() == null || request.weightKg() == null) {
			throw badRequest("INVALID_CARGO", "LCL 견적은 CBM과 중량이 필요합니다.");
		}
		return new Cargo(TransportMode.LCL, Map.of(), request.cbm(), request.weightKg());
	}

	private static BusinessException badRequest(String code, String detail) {
		return new BusinessException(HttpStatus.BAD_REQUEST, code, detail);
	}

}
