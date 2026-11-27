package com.portlite.booking;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.SHIPPER2;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.portlite.TestcontainersConfiguration;
import com.portlite.booking.BookingService.BookingResponse;
import com.portlite.booking.BookingService.Requested;
import com.portlite.identity.CurrentUser;
import com.portlite.identity.Role;
import com.portlite.quote.QuoteApi;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BookingApiTests {

	static final LocalDate ETD = LocalDate.now(ZoneOffset.UTC).plusDays(10);

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	BookingService bookingService;

	@MockitoSpyBean
	QuoteApi quoteApi;

	@Test
	void 견적을_수락하면_부킹을_만들고_재요청은_같은_부킹을_돌려준다() throws Exception {
		long quoteId = createQuote();

		int bookingId = JsonPath.read(requestBooking(SHIPPER1, quoteId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.bookingNo", startsWith("BK-")))
			.andExpect(jsonPath("$.pol").value("KRPUS"))
			.andReturn().getResponse().getContentAsString(), "$.id");

		requestBooking(SHIPPER1, quoteId).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(bookingId));
		mvc.perform(get("/api/quotes/" + quoteId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.status").value("ACCEPTED"));
	}

	@Test
	void 만료된_견적은_수락할_수_없다() throws Exception {
		long quoteId = createQuote();
		jdbc.update("UPDATE quote SET valid_until = now() - interval '1 second' WHERE id = ?", quoteId);

		requestBooking(SHIPPER1, quoteId)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));
		assertThat(bookingCount(quoteId)).isZero();
		mvc.perform(get("/api/quotes/" + quoteId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.status").value("EXPIRED"));
	}

	@Test
	void 다른_화주의_견적은_수락_전후_모두_404이고_운영자는_수락할_수_없다() throws Exception {
		long quoteId = createQuote();
		requestBooking(SHIPPER2, quoteId).andExpect(status().isNotFound());
		requestBooking(OPERATOR, quoteId).andExpect(status().isForbidden());

		requestBooking(SHIPPER1, quoteId).andExpect(status().isCreated());
		requestBooking(SHIPPER2, quoteId).andExpect(status().isNotFound());
	}

	@Test
	void 동시_수락은_부킹_하나만_만들고_모두_같은_부킹을_받는다() throws Exception {
		long quoteId = createQuote();
		CurrentUser shipper = user(SHIPPER1, Role.SHIPPER);

		List<Requested> results = concurrently(8, () -> bookingService.request(shipper, quoteId));

		assertThat(results).extracting(r -> r.booking().id()).containsOnly(results.get(0).booking().id());
		assertThat(results).filteredOn(Requested::created).hasSize(1);
		assertThat(bookingCount(quoteId)).isEqualTo(1);
	}

	@Test
	void 승인하면_선적과_선사_전달_메시지를_만들고_재승인은_같은_선적을_돌려준다() throws Exception {
		long bookingId = createBooking();

		String body = approve(OPERATOR, bookingId)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.shipment.shipmentNo", startsWith("SH-")))
			.andExpect(jsonPath("$.shipment.carrierBookingRef", startsWith("PLC")))
			.andExpect(jsonPath("$.shipment.status").value("BOOKED"))
			.andReturn().getResponse().getContentAsString();
		int shipmentId = JsonPath.read(body, "$.shipment.id");
		String ref = JsonPath.read(body, "$.shipment.carrierBookingRef");

		approve(OPERATOR, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.shipment.id").value(shipmentId));
		reject(OPERATOR, bookingId, "중복").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("BOOKING_ALREADY_DECIDED"));

		mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.originalEta").value(ETD.plusDays(14) + "T00:00:00Z"))
			.andExpect(jsonPath("$.latestEta").value(ETD.plusDays(14) + "T00:00:00Z"));

		assertThat(jdbc.queryForList("""
				SELECT topic, payload->>'messageType' AS type, payload->>'plannedEtd' AS etd,
				       payload->'containers'->0->>'containerType' AS container, payload->>'messageId' = id::text AS id_matches
				FROM outbox_event WHERE message_key = ?""", ref))
			.singleElement()
			.satisfies(row -> assertThat(row).containsEntry("topic", "carrier.booking.requests")
				.containsEntry("type", "SHIPMENT_BOOKED")
				.containsEntry("etd", ETD.toString())
				.containsEntry("container", "20GP")
				.containsEntry("id_matches", true));
	}

	@Test
	void 거절은_사유가_필요하고_거절된_부킹은_승인할_수_없다() throws Exception {
		long bookingId = createBooking();
		reject(OPERATOR, bookingId, " ").andExpect(status().isBadRequest());

		reject(OPERATOR, bookingId, "선복 부족")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"))
			.andExpect(jsonPath("$.rejectReason").value("선복 부족"))
			.andExpect(jsonPath("$.shipment").isEmpty());
		approve(OPERATOR, bookingId).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM shipment WHERE booking_id = ?", Long.class, bookingId))
			.isZero();
	}

	@Test
	void 동시_승인은_선적과_메시지를_하나만_만든다() throws Exception {
		long bookingId = createBooking();
		CurrentUser operator = user(OPERATOR, Role.OPERATOR);

		List<BookingResponse> results = concurrently(8, () -> bookingService.approve(operator, bookingId));

		assertThat(results).extracting(r -> r.shipment().id()).containsOnly(results.get(0).shipment().id());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM shipment WHERE booking_id = ?", Long.class, bookingId))
			.isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE message_key = ?", Long.class,
				results.get(0).shipment().carrierBookingRef()))
			.isEqualTo(1);
	}

	@Test
	void 승인과_겹친_목록_조회는_같은_시점의_부킹과_선적을_반환한다() throws Exception {
		long bookingId = createBooking();
		String operator = bearer(mvc, OPERATOR);
		CountDownLatch bookingRead = new CountDownLatch(1);
		CountDownLatch approvalCommitted = new CountDownLatch(1);
		doAnswer(invocation -> {
			bookingRead.countDown();
			assertThat(approvalCommitted.await(10, TimeUnit.SECONDS)).isTrue();
			return invocation.callRealMethod();
		}).when(quoteApi).snapshots(anyCollection());

		try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
			Future<ResultActions> pending = pool.submit(() -> mvc.perform(get("/api/bookings")
				.param("status", "PENDING").header("Authorization", operator)));
			try {
				assertThat(bookingRead.await(10, TimeUnit.SECONDS)).isTrue();
				approve(OPERATOR, bookingId).andExpect(status().isOk());
			} finally {
				approvalCommitted.countDown();
			}
			String body = pending.get(10, TimeUnit.SECONDS).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
			List<Map<String, Object>> matches = JsonPath.read(body, "$[?(@.id == " + bookingId + ")]");
			assertThat(matches).singleElement().satisfies(booking -> assertThat(booking)
				.containsEntry("status", "PENDING").containsEntry("shipment", null));
		}
		mvc.perform(get("/api/bookings/" + bookingId).header("Authorization", operator))
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.shipment.id").isNumber());
	}

	@Test
	void 아웃박스_저장_실패는_승인과_선적_생성을_함께_롤백한다() throws Exception {
		long bookingId = createBooking();
		Long outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_event", Long.class);
		jdbc.execute("ALTER TABLE outbox_event ADD CONSTRAINT test_reject_outbox CHECK (message_key = '') NOT VALID");
		try {
			assertThatThrownBy(() -> approve(OPERATOR, bookingId)).hasStackTraceContaining("test_reject_outbox");
			mvc.perform(get("/api/bookings/" + bookingId).header("Authorization", bearer(mvc, SHIPPER1)))
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.shipment").isEmpty());
			assertThat(jdbc.queryForObject("SELECT count(*) FROM shipment WHERE booking_id = ?", Long.class, bookingId))
				.isZero();
			assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event", Long.class)).isEqualTo(outboxCount);
		} finally {
			jdbc.execute("ALTER TABLE outbox_event DROP CONSTRAINT test_reject_outbox");
		}
		approve(OPERATOR, bookingId).andExpect(status().isOk());
	}

	@Test
	void 호출자_트랜잭션_없이_견적을_수락할_수_없다() throws Exception {
		long quoteId = createQuote();
		CurrentUser shipper = user(SHIPPER1, Role.SHIPPER);
		assertThatThrownBy(() -> quoteApi.accept(shipper, quoteId)).isInstanceOf(IllegalTransactionStateException.class);
		mvc.perform(get("/api/quotes/" + quoteId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.status").value("ISSUED"));
	}

	@Test
	void 발급_번호가_기본_자릿수를_초과해도_전체_숫자를_보존한다() throws Exception {
		Map<String, Long> prior = new LinkedHashMap<>();
		try {
			for (var sequence : Map.of("booking_no_seq", 1_000_000L, "shipment_no_seq", 1_000_000L,
					"carrier_booking_ref_seq", 10_000_000L).entrySet()) {
				prior.put(sequence.getKey(), jdbc.queryForObject("SELECT nextval(CAST(? AS regclass))", Long.class,
						sequence.getKey()));
				jdbc.queryForObject("SELECT setval(CAST(? AS regclass), ?, false)", Long.class, sequence.getKey(),
						sequence.getValue());
			}
			approve(OPERATOR, createBooking()).andExpect(status().isOk())
				.andExpect(jsonPath("$.bookingNo").value("BK-1000000"))
				.andExpect(jsonPath("$.shipment.shipmentNo").value("SH-1000000"))
				.andExpect(jsonPath("$.shipment.carrierBookingRef").value("PLC10000000"));
		} finally {
			prior.forEach((name, next) -> jdbc.queryForObject("SELECT setval(CAST(? AS regclass), ?, false)",
					Long.class, name, next));
		}
	}

	@Test
	void 역할과_소유권에_따라_접근을_제한한다() throws Exception {
		long pendingId = createBooking();
		long approvedId = createBooking();
		approve(OPERATOR, approvedId);

		approve(SHIPPER1, pendingId).andExpect(status().isForbidden());
		reject(SHIPPER1, pendingId, "x").andExpect(status().isForbidden());

		mvc.perform(get("/api/bookings/" + pendingId).header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/bookings").header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(jsonPath("$[*].id", not(hasItem((int) pendingId))));
		mvc.perform(get("/api/bookings").param("status", "PENDING").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(jsonPath("$[*].id", hasItem((int) pendingId)))
			.andExpect(jsonPath("$[*].id", not(hasItem((int) approvedId))));

		int shipmentId = JsonPath.read(mvc.perform(get("/api/bookings/" + approvedId)
			.header("Authorization", bearer(mvc, SHIPPER1))).andReturn().getResponse().getContentAsString(),
				"$.shipment.id");
		mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/shipments").header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(jsonPath("$[*].id", not(hasItem(shipmentId))));
		mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk());
	}

	private long createQuote() throws Exception {
		String body = mvc.perform(post("/api/quotes").header("Authorization", bearer(mvc, SHIPPER1))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"pol":"KRPUS","pod":"USLAX","mode":"FCL","containers":[{"containerType":"20GP","quantity":1}],"etd":"%s"}"""
					.formatted(ETD)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	@Test
	void 운영자만_출항_전_선적을_취소하고_반복_취소는_같은_결과를_반환한다() throws Exception {
		String approved = approve(OPERATOR, createBooking()).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		int shipmentId = JsonPath.read(approved, "$.shipment.id");
		String ref = JsonPath.read(approved, "$.shipment.carrierBookingRef");
		String route = "/api/shipments/" + shipmentId + "/cancel";

		mvc.perform(post(route).header("Authorization", bearer(mvc, SHIPPER1))).andExpect(status().isForbidden());
		for (int i = 0; i < 2; i++) {
			mvc.perform(post(route).header("Authorization", bearer(mvc, OPERATOR)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.delayed").value(false));
		}
		mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
		assertThat(jdbc.queryForList("""
				SELECT topic, payload->>'carrierBookingRef' AS ref, payload->>'schemaVersion' AS schema,
				       payload->>'messageId' = id::text AS id_matches
				FROM outbox_event WHERE message_key = ? AND payload->>'messageType' = 'SHIPMENT_CANCELLED'""", ref))
			.singleElement().satisfies(row -> assertThat(row).containsEntry("topic", "carrier.booking.requests")
				.containsEntry("ref", ref).containsEntry("schema", "1").containsEntry("id_matches", true));
	}

	@Test
	void 출항하거나_도착한_선적은_취소할_수_없다() throws Exception {
		String approved = approve(OPERATOR, createBooking()).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		int shipmentId = JsonPath.read(approved, "$.shipment.id");
		String ref = JsonPath.read(approved, "$.shipment.carrierBookingRef");
		String operator = bearer(mvc, OPERATOR);

		for (String shipmentStatus : List.of("DEPARTED", "ARRIVED")) {
			jdbc.update("UPDATE shipment SET status = ? WHERE id = ?", shipmentStatus, shipmentId);
			mvc.perform(post("/api/shipments/" + shipmentId + "/cancel").header("Authorization", operator))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SHIPMENT_NOT_CANCELLABLE"));
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE message_key = ?", Long.class, ref))
			.isEqualTo(1);
	}

	private long createBooking() throws Exception {
		String body = requestBooking(SHIPPER1, createQuote()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	private ResultActions requestBooking(String email, long quoteId) throws Exception {
		return mvc.perform(post("/api/bookings").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content("{\"quoteId\":" + quoteId + "}"));
	}

	private ResultActions approve(String email, long bookingId) throws Exception {
		return mvc.perform(post("/api/bookings/" + bookingId + "/approve").header("Authorization", bearer(mvc, email)));
	}

	private ResultActions reject(String email, long bookingId, String reason) throws Exception {
		return mvc.perform(post("/api/bookings/" + bookingId + "/reject").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
	}

	private long bookingCount(long quoteId) {
		return jdbc.queryForObject("SELECT count(*) FROM booking WHERE quote_id = ?", Long.class, quoteId);
	}

	private CurrentUser user(String email, Role role) {
		return new CurrentUser(jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email), role);
	}

	/** 모든 작업을 동시에 출발시킨다. 하나라도 예외가 나면 테스트가 실패한다. */
	private static <T> List<T> concurrently(int threads, Callable<T> task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

}
