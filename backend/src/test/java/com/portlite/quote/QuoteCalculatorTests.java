package com.portlite.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.portlite.common.BusinessException;
import com.portlite.quote.QuoteCalculator.Cargo;
import com.portlite.quote.QuoteCalculator.Priced;
import org.junit.jupiter.api.Test;

class QuoteCalculatorTests {

	static final LocalDate FROM = LocalDate.parse("2026-01-01");

	static final LocalDate TO = LocalDate.parse("2030-12-31");

	@Test
	void FCL은_컨테이너_타입별로_운임과_부대비용을_계산하고_BL당_비용은_한_번만_붙인다() {
		Map<String, Integer> containers = new LinkedHashMap<>();
		containers.put("40HC", 2);
		containers.put("20GP", 1);
		List<RateCard> rates = List.of(fcl("40HC", "2700", 14), fcl("20GP", "1800", 14));
		List<Surcharge> surcharges = List.of(
				surcharge("THC", TransportMode.FCL, "40HC", "KRPUS", ChargeSide.ORIGIN, ChargeBasis.PER_CONTAINER, "210000", "KRW"),
				surcharge("THC", TransportMode.FCL, "20GP", "KRPUS", ChargeSide.ORIGIN, ChargeBasis.PER_CONTAINER, "150000", "KRW"),
				surcharge("THC", TransportMode.FCL, "40HC", "USLAX", ChargeSide.DESTINATION, ChargeBasis.PER_CONTAINER, "600", "USD"),
				surcharge("THC", TransportMode.FCL, "40HC", "KRINC", ChargeSide.ORIGIN, ChargeBasis.PER_CONTAINER, "200000", "KRW"),
				surcharge("BAF", TransportMode.FCL, null, null, null, ChargeBasis.PER_CONTAINER, "120", "USD"),
				surcharge("DOC", TransportMode.FCL, null, null, null, ChargeBasis.PER_BL, "50000", "KRW"),
				surcharge("CFS", TransportMode.LCL, null, "KRPUS", ChargeSide.ORIGIN, ChargeBasis.PER_WM, "25000", "KRW"));

		Priced priced = QuoteCalculator.price("KRPUS", "USLAX", new Cargo(TransportMode.FCL, containers, null, null),
				rates, surcharges);

		assertThat(priced.lines()).extracting(l -> l.code() + ":" + l.containerType() + ":" + l.amount().toPlainString())
			.containsExactly(
					"OFR:40HC:5400.00", "THC:40HC:420000", "BAF:40HC:240.00", "THC:40HC:1200.00",
					"OFR:20GP:1800.00", "THC:20GP:150000", "BAF:20GP:120.00",
					"DOC:null:50000");
	}

	@Test
	void LCL은_RT_기준으로_계산하고_통화별_자릿수로_반올림한다() {
		// RT = max(1.2 CBM, 1.2345 톤) → 1.235 (올림)
		Cargo cargo = new Cargo(TransportMode.LCL, Map.of(), new BigDecimal("1.2"), new BigDecimal("1234.5"));
		List<Surcharge> surcharges = List.of(
				surcharge("CFS", TransportMode.LCL, null, "KRPUS", ChargeSide.ORIGIN, ChargeBasis.PER_WM, "25000", "KRW"),
				surcharge("DOC", TransportMode.LCL, null, null, null, ChargeBasis.PER_BL, "50000", "KRW"));

		Priced priced = QuoteCalculator.price("KRPUS", "USLAX", cargo, List.of(lcl("45", 18)), surcharges);

		assertThat(priced.lines()).extracting(l -> l.code() + ":" + l.quantity() + ":" + l.amount().toPlainString())
			.containsExactly("OFR:1.235:55.58", "CFS:1.235:30875", "DOC:1:50000");
	}

	@Test
	void RT는_최소_1이다() {
		assertThat(QuoteCalculator.revenueTon(new BigDecimal("0.3"), new BigDecimal("200"))).isEqualByComparingTo("1");
		assertThat(QuoteCalculator.revenueTon(new BigDecimal("2.5"), new BigDecimal("3200"))).isEqualByComparingTo("3.2");
	}

	@Test
	void 요청한_컨테이너_타입의_운임이_없으면_RATE_NOT_FOUND() {
		Cargo cargo = new Cargo(TransportMode.FCL, Map.of("40HC", 1), null, null);
		assertThatThrownBy(() -> QuoteCalculator.price("KRINC", "CNSHA", cargo, List.of(fcl("20GP", "350", 3)), List.of()))
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("RATE_NOT_FOUND"));
	}

	@Test
	void 여러_운임을_쓰면_가장_긴_운송일수와_가장_이른_만료일을_쓴다() {
		Map<String, Integer> containers = new LinkedHashMap<>();
		containers.put("20GP", 1);
		containers.put("40GP", 1);
		RateCard shortLived = new RateCard("KRPUS", "USLAX", TransportMode.FCL, "40GP", new BigDecimal("2600"), "USD",
				16, FROM, LocalDate.parse("2026-12-15"));

		Priced priced = QuoteCalculator.price("KRPUS", "USLAX", new Cargo(TransportMode.FCL, containers, null, null),
				List.of(fcl("20GP", "1800", 14), shortLived), List.of());

		assertThat(priced.transitDays()).isEqualTo(16);
		assertThat(priced.rateValidTo()).isEqualTo(LocalDate.parse("2026-12-15"));
	}

	@Test
	void 유효기간은_발행_7일_후와_운임_만료_다음날_0시_중_빠른_시각이다() {
		Instant issuedAt = Instant.parse("2026-12-01T10:00:00Z");
		assertThat(QuoteCalculator.validUntil(issuedAt, TO)).isEqualTo(Instant.parse("2026-12-08T10:00:00Z"));
		assertThat(QuoteCalculator.validUntil(issuedAt, LocalDate.parse("2026-12-03")))
			.isEqualTo(Instant.parse("2026-12-04T00:00:00Z"));
	}

	private static RateCard fcl(String type, String amount, int transitDays) {
		return new RateCard("KRPUS", "USLAX", TransportMode.FCL, type, new BigDecimal(amount), "USD", transitDays, FROM, TO);
	}

	private static RateCard lcl(String amount, int transitDays) {
		return new RateCard("KRPUS", "USLAX", TransportMode.LCL, null, new BigDecimal(amount), "USD", transitDays, FROM, TO);
	}

	private static Surcharge surcharge(String code, TransportMode mode, String type, String port, ChargeSide side,
			ChargeBasis basis, String amount, String currency) {
		return new Surcharge(code, mode, type, port, side, basis, new BigDecimal(amount), currency);
	}

}
