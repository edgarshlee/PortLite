package com.portlite.quote;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import com.portlite.identity.CurrentUser;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class QuoteController {

	private final QuoteService quotes;

	private final PortRepository ports;

	QuoteController(QuoteService quotes, PortRepository ports) {
		this.quotes = quotes;
		this.ports = ports;
	}

	@PostMapping("/api/quotes")
	@PreAuthorize("hasRole('SHIPPER')")
	@ResponseStatus(HttpStatus.CREATED)
	QuoteResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateQuoteRequest request) {
		return quotes.issue(CurrentUser.from(jwt), request);
	}

	@GetMapping("/api/quotes")
	List<QuoteResponse> list(@AuthenticationPrincipal Jwt jwt) {
		return quotes.list(CurrentUser.from(jwt));
	}

	@GetMapping("/api/quotes/{id}")
	QuoteResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return quotes.get(CurrentUser.from(jwt), id);
	}

	@GetMapping("/api/ports")
	List<PortResponse> ports() {
		return ports.findAll().stream()
			.map(p -> new PortResponse(p.code, p.name, p.country, p.latitude, p.longitude))
			.toList();
	}

	record CreateQuoteRequest(
			@NotNull @Pattern(regexp = "[A-Z]{5}") String pol,
			@NotNull @Pattern(regexp = "[A-Z]{5}") String pod,
			@NotNull TransportMode mode,
			@Valid List<ContainerRequest> containers,
			@Positive @Digits(integer = 9, fraction = 3) BigDecimal cbm,
			@Positive @Digits(integer = 9, fraction = 3) BigDecimal weightKg,
			@NotNull LocalDate etd) {
	}

	record ContainerRequest(@NotNull @Pattern(regexp = "20GP|40GP|40HC") String containerType,
			@Min(1) @Max(999) int quantity) {
	}

	record PortResponse(String code, String name, String country, BigDecimal latitude, BigDecimal longitude) {
	}

	/** 금액은 통화 소수 자릿수에 맞춘 문자열이다(예: USD "9210.00", KRW "620000"). */
	record QuoteResponse(long id, QuoteStatus status, String pol, String pod, TransportMode mode,
			List<QuoteContainer> containers, String cbm, String weightKg, LocalDate etd, int transitDays,
			Instant validUntil, Instant createdAt, Instant acceptedAt, List<LineResponse> lines, List<Money> totals) {

		static QuoteResponse from(Quote q, Instant now) {
			Map<String, BigDecimal> totals = new LinkedHashMap<>();
			q.lines.forEach(line -> totals.merge(line.currency(), line.amount(), BigDecimal::add));
			return new QuoteResponse(q.id, q.displayStatus(now), q.pol, q.pod, q.mode, List.copyOf(q.containers),
					plain(q.cbm), plain(q.weightKg), q.etd, q.transitDays, q.validUntil, q.createdAt, q.acceptedAt,
					q.lines.stream().map(LineResponse::from).toList(),
					totals.entrySet().stream().map(e -> Money.of(e.getKey(), e.getValue())).toList());
		}

		private static String plain(BigDecimal value) {
			return value == null ? null : value.stripTrailingZeros().toPlainString();
		}

	}

	record LineResponse(String code, String containerType, String portCode, ChargeBasis basis, String unitAmount, String quantity,
			String currency, String amount) {

		static LineResponse from(QuoteLine line) {
			return new LineResponse(line.code(), line.containerType(), line.portCode(), line.basis(),
					Money.format(line.currency(), line.unitAmount()), line.quantity().stripTrailingZeros().toPlainString(),
					line.currency(), Money.format(line.currency(), line.amount()));
		}

	}

	record Money(String currency, String amount) {

		static Money of(String currency, BigDecimal amount) {
			return new Money(currency, format(currency, amount));
		}

		static String format(String currency, BigDecimal amount) {
			return amount.setScale(Currency.getInstance(currency).getDefaultFractionDigits(), RoundingMode.HALF_UP)
				.toPlainString();
		}

	}

}
