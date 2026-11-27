package com.portlite.quote;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.portlite.common.BusinessException;

import org.springframework.http.HttpStatus;

/** 운임표와 부대비용으로 견적 라인을 계산한다. 규칙은 docs/domain-model.md 3장. */
final class QuoteCalculator {

	static final Duration QUOTE_VALIDITY = Duration.ofDays(7);

	/** 출발지 → 공통 → 도착지 순으로 표시한다. */
	private static final Comparator<Surcharge> DISPLAY_ORDER = Comparator
		.<Surcharge>comparingInt(s -> s.side == null ? 1 : s.side == ChargeSide.ORIGIN ? 0 : 2)
		.thenComparing(s -> s.code);

	/** 같은 조건의 운임이 겹치면 가장 최근에 시작한 운임을 쓴다. */
	private static final Comparator<RateCard> LATEST_RATE = Comparator.<RateCard, LocalDate>comparing(r -> r.validFrom)
		.thenComparing(r -> r.id, Comparator.nullsFirst(Comparator.naturalOrder()));

	private QuoteCalculator() {
	}

	/** FCL은 컨테이너 타입별 수량(요청 순서 유지), LCL은 부피·중량. */
	record Cargo(TransportMode mode, Map<String, Integer> containers, BigDecimal cbm, BigDecimal weightKg) {
	}

	record Priced(List<QuoteLine> lines, int transitDays, LocalDate rateValidTo) {
	}

	static Priced price(String pol, String pod, Cargo cargo, List<RateCard> rates, List<Surcharge> surcharges) {
		List<Surcharge> applicable = surcharges.stream()
			.filter(s -> s.mode == cargo.mode() && portMatches(s, pol, pod))
			.sorted(DISPLAY_ORDER)
			.toList();
		List<QuoteLine> lines = new ArrayList<>();
		List<RateCard> used = new ArrayList<>();

		if (cargo.mode() == TransportMode.FCL) {
			for (Map.Entry<String, Integer> container : cargo.containers().entrySet()) {
				String type = container.getKey();
				BigDecimal quantity = BigDecimal.valueOf(container.getValue());
				RateCard rate = pick(rates, type);
				used.add(rate);
				lines.add(line("OFR", type, null, rate.basis, rate.amount, quantity, rate.currency));
				for (Surcharge s : applicable) {
					if (s.basis == ChargeBasis.PER_CONTAINER && (s.containerType == null || s.containerType.equals(type))) {
						lines.add(line(s.code, type, s.portCode, s.basis, s.amount, quantity, s.currency));
					}
				}
			}
		}
		else {
			RateCard rate = pick(rates, null);
			used.add(rate);
			BigDecimal revenueTon = revenueTon(cargo.cbm(), cargo.weightKg());
			lines.add(line("OFR", null, null, rate.basis, rate.amount, revenueTon, rate.currency));
			for (Surcharge s : applicable) {
				if (s.basis == ChargeBasis.PER_WM) {
					lines.add(line(s.code, null, s.portCode, s.basis, s.amount, revenueTon, s.currency));
				}
			}
		}

		// B/L당 비용은 컨테이너 타입 수와 무관하게 견적당 한 번
		for (Surcharge s : applicable) {
			if (s.basis == ChargeBasis.PER_BL && (s.containerType == null || cargo.containers().containsKey(s.containerType))) {
				lines.add(line(s.code, null, s.portCode, s.basis, s.amount, BigDecimal.ONE, s.currency));
			}
		}

		int transitDays = used.stream().mapToInt(r -> r.transitDays).max().orElseThrow();
		LocalDate rateValidTo = used.stream().map(r -> r.validTo).min(Comparator.naturalOrder()).orElseThrow();
		return new Priced(List.copyOf(lines), transitDays, rateValidTo);
	}

	/** 발행 후 7일과 운임 만료일 다음 날 00:00 UTC 중 빠른 시각. 이 시각부터 만료다. */
	static Instant validUntil(Instant issuedAt, LocalDate rateValidTo) {
		Instant rateExpiry = rateValidTo.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
		Instant byPolicy = issuedAt.plus(QUOTE_VALIDITY);
		return byPolicy.isBefore(rateExpiry) ? byPolicy : rateExpiry;
	}

	/** max(CBM, 톤), 최소 1. 소수 셋째 자리에서 올림해 과소 청구를 막는다. */
	static BigDecimal revenueTon(BigDecimal cbm, BigDecimal weightKg) {
		BigDecimal ton = weightKg.movePointLeft(3);
		return cbm.max(ton).max(BigDecimal.ONE).setScale(3, RoundingMode.UP);
	}

	private static boolean portMatches(Surcharge s, String pol, String pod) {
		if (s.side == null) {
			return true;
		}
		return s.portCode.equals(s.side == ChargeSide.ORIGIN ? pol : pod);
	}

	private static RateCard pick(List<RateCard> rates, String containerType) {
		return rates.stream()
			.filter(r -> Objects.equals(r.containerType, containerType))
			.max(LATEST_RATE)
			.orElseThrow(() -> new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, "RATE_NOT_FOUND",
					"해당 항로·출항일에 적용할 운임이 없습니다" + (containerType == null ? "." : ": " + containerType)));
	}

	private static QuoteLine line(String code, String containerType, String portCode, ChargeBasis basis, BigDecimal unitAmount,
			BigDecimal quantity, String currency) {
		int digits = Currency.getInstance(currency).getDefaultFractionDigits();
		BigDecimal amount = unitAmount.multiply(quantity).setScale(digits, RoundingMode.HALF_UP);
		return new QuoteLine(code, containerType, portCode, basis, unitAmount, quantity, currency, amount);
	}

}
