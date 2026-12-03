package com.portlite.shipment;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.SHIPPER2;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import com.jayway.jsonpath.JsonPath;
import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** docs/milestone-tracking/api.md 시나리오 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MilestoneApiTests {

	static final LocalDate ETD = LocalDate.now(ZoneOffset.UTC).plusDays(10);

	@Autowired
	MockMvc mvc;

	ShipmentTestSupport support;

	String operator;

	@BeforeEach
	void setUp() throws Exception {
		support = new ShipmentTestSupport(mvc);
		operator = bearer(mvc, OPERATOR);
	}

	@Test
	void 승인_직후_선적에_6단계가_생기고_출항_도착_예정일이_채워진다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];

		String body = mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.docCutoffAt").doesNotExist())
			.andExpect(jsonPath("$.milestones.length()").value(6))
			.andExpect(jsonPath("$.milestones[*].code").value(contains("BOOKING_CONFIRMED",
					"CARGO_READY", "GATE_IN", "DEPARTURE", "ARRIVAL", "DELIVERY")))
			.andExpect(jsonPath("$.milestones[0].state").value("DONE"))
			.andExpect(jsonPath("$.milestones[0].editable").value(false))
			.andExpect(jsonPath("$.milestones[0].undoable").value(false))
			.andExpect(jsonPath("$.milestones[0].updatedSource").value("SYSTEM"))
			.andExpect(jsonPath("$.milestones[1].state").value("UPCOMING"))
			.andExpect(jsonPath("$.milestones[1].plannedAt").doesNotExist())
			.andExpect(jsonPath("$.milestones[1].updatedSource").doesNotExist())
			.andExpect(jsonPath("$.milestones[1].editable").value(true))
			.andExpect(jsonPath("$.milestones[3].state").value("UPCOMING"))
			.andExpect(jsonPath("$.milestones[3].plannedAt").value(ETD + "T00:00:00Z"))
			.andExpect(jsonPath("$.milestones[3].originalPlannedAt").value(ETD + "T00:00:00Z"))
			.andExpect(jsonPath("$.milestones[5].state").value("UPCOMING"))
			.andReturn().getResponse().getContentAsString();
		String eta = JsonPath.read(body, "$.originalEta");
		assertThat((String) JsonPath.read(body, "$.milestones[4].plannedAt")).isEqualTo(eta);
		assertThat((String) JsonPath.read(body, "$.milestones[4].originalPlannedAt")).isEqualTo(eta);

		mvc.perform(get("/api/shipments/" + shipmentId + "/milestone-changes").header("Authorization", operator))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[*].subject").value(contains("ARRIVAL", "DEPARTURE",
					"BOOKING_CONFIRMED")))
			.andExpect(jsonPath("$[2].changeType").value("ACTUAL"))
			.andExpect(jsonPath("$[0].source").value("SYSTEM"))
			.andExpect(jsonPath("$[0].changedBy").doesNotExist());
	}

	@Test
	void 출항을_기록하면_DEPARTED가_되고_배정이_잠긴다() throws Exception {
		long[] ids = support.approvedShipment(SHIPPER1, ETD);
		support.actual(operator, ids[0], "DEPARTURE", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DEPARTED"))
			.andExpect(jsonPath("$.milestones[3].state").value("DONE"))
			.andExpect(jsonPath("$.milestones[3].late").value(false))
			.andExpect(jsonPath("$.milestones[3].undoable").value(true))
			.andExpect(jsonPath("$.milestones[3].updatedByRole").value("OPERATOR"))
			.andExpect(jsonPath("$.milestones[1].state").value("SKIPPED"))
			.andExpect(jsonPath("$.milestones[2].state").value("SKIPPED"));

		allocate(ids[1]).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALLOCATION_LOCKED"));
	}

	@Test
	void 출항_없이_도착만_기록해도_ARRIVED가_되고_출항은_기록_없음이다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		support.actual(operator, shipmentId, "ARRIVAL", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ARRIVED"))
			.andExpect(jsonPath("$.delayed").value(false))
			.andExpect(jsonPath("$.milestones[3].state").value("SKIPPED"))
			.andExpect(jsonPath("$.milestones[4].state").value("DONE"));
	}

	@Test
	void 도착_예정을_24시간_넘게_늦추면_ETA_지연이다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		Instant eta = Instant.parse(JsonPath.read(shipmentJson(shipmentId), "$.originalEta"));

		support.plan(operator, shipmentId, "ARRIVAL", plan(eta.plus(Duration.ofHours(24)), "PORT_CONGESTION", null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.delayed").value(false))
			.andExpect(jsonPath("$.latestEta").value(eta.plus(Duration.ofHours(24)).toString()));
		support.plan(operator, shipmentId, "ARRIVAL", plan(eta.plus(Duration.ofHours(25)), "PORT_CONGESTION", null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.delayed").value(true))
			.andExpect(jsonPath("$.latestEta").value(eta.plus(Duration.ofHours(25)).toString()))
			.andExpect(jsonPath("$.milestones[4].originalPlannedAt").value(eta.toString()))
			.andExpect(jsonPath("$.milestones[4].reasonCode").value("PORT_CONGESTION"));
	}

	@Test
	void 예정일을_늦추거나_늦게_완료하면_사유가_필요하다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		Instant eta = Instant.parse(JsonPath.read(shipmentJson(shipmentId), "$.originalEta"));

		support.plan(operator, shipmentId, "ARRIVAL", plan(eta.plus(Duration.ofDays(2)), null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("DELAY_REASON_REQUIRED"));
		support.plan(operator, shipmentId, "ARRIVAL", plan(eta.plus(Duration.ofDays(2)), "OTHER", " "))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("DELAY_REASON_REQUIRED"));
		// 앞당기기·처음 입력은 사유 없이 된다
		support.plan(operator, shipmentId, "ARRIVAL", plan(eta.minus(Duration.ofDays(1)), null, null))
			.andExpect(status().isOk());

		Instant threeDaysAgo = Instant.now().minus(Duration.ofDays(3));
		support.plan(operator, shipmentId, "CARGO_READY", plan(threeDaysAgo, null, null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.milestones[1].state").value("OVERDUE"));
		support.actual(operator, shipmentId, "CARGO_READY", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("DELAY_REASON_REQUIRED"));
		support.actual(operator, shipmentId, "CARGO_READY",
				actual(Instant.now().minusSeconds(60), "SUPPLIER_DELAY", "원자재 입고 지연"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.milestones[1].state").value("DONE"))
			.andExpect(jsonPath("$.milestones[1].late").value(true))
			.andExpect(jsonPath("$.milestones[1].note").value("원자재 입고 지연"));
	}

	@Test
	void 미래_실제일_완료_단계_예정_변경_부킹_승인_변경은_거부된다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];

		support.actual(operator, shipmentId, "DEPARTURE", actual(Instant.now().plus(Duration.ofHours(1)), null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("ACTUAL_IN_FUTURE"));
		support.plan(operator, shipmentId, "BOOKING_CONFIRMED", plan(Instant.now(), null, null))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_NOT_EDITABLE"));
		support.actual(operator, shipmentId, "BOOKING_CONFIRMED", actual(Instant.now(), null, null))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_NOT_EDITABLE"));

		support.actual(operator, shipmentId, "GATE_IN", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isOk());
		support.plan(operator, shipmentId, "GATE_IN", plan(Instant.now(), null, null))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_ALREADY_DONE"));
	}

	@Test
	void 같은_값을_다시_보내면_200이고_이력이_늘지_않는다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		String at = Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString();
		String body = "{\"actualAt\":\"" + at + "\"}";

		support.actual(operator, shipmentId, "GATE_IN", body).andExpect(status().isOk());
		int before = changeCount(shipmentId);
		support.actual(operator, shipmentId, "GATE_IN", body).andExpect(status().isOk());
		support.plan(operator, shipmentId, "DEPARTURE", plan(ETD.atStartOfDay(ZoneOffset.UTC).toInstant(), null, null))
			.andExpect(status().isOk());
		assertThat(changeCount(shipmentId)).isEqualTo(before);
	}

	@Test
	void 마이크로초보다_정밀한_시각을_다시_보내도_멱등이다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		// 저장은 마이크로초까지라 잘라서 비교하지 않으면 재전송이 "늦춤"으로 보여 422가 났다
		String planned = plan(Instant.parse("2026-11-01T00:00:00.123456100Z"), null, null);
		String actual = actual(Instant.parse("2026-11-02T00:00:00.123456100Z"), "SUPPLIER_DELAY", null);
		String cutoffs = "{\"docCutoffAt\":\"2026-12-08T08:00:00.123456100Z\",\"cargoCutoffAt\":null}";

		support.plan(operator, shipmentId, "CARGO_READY", planned)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.milestones[1].plannedAt").value("2026-11-01T00:00:00.123456Z"));
		support.cutoffs(operator, shipmentId, cutoffs).andExpect(status().isOk());
		int before = changeCount(shipmentId);
		support.plan(operator, shipmentId, "CARGO_READY", planned).andExpect(status().isOk());
		support.cutoffs(operator, shipmentId, cutoffs).andExpect(status().isOk());
		assertThat(changeCount(shipmentId)).isEqualTo(before);

		support.actual(operator, shipmentId, "CARGO_READY", actual)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.milestones[1].actualAt").value("2026-11-02T00:00:00.123456Z"));
		support.actual(operator, shipmentId, "CARGO_READY", actual).andExpect(status().isOk());
		assertThat(changeCount(shipmentId)).isEqualTo(before + 1);
	}

	@Test
	void 취소된_선적은_바꿀_수_없다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		mvc.perform(post("/api/shipments/" + shipmentId + "/cancel").header("Authorization", operator))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.milestones[3].editable").value(false));

		support.actual(operator, shipmentId, "DEPARTURE", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("SHIPMENT_CANCELLED"));
		support.plan(operator, shipmentId, "CARGO_READY", plan(Instant.now(), null, null))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("SHIPMENT_CANCELLED"));
	}

	@Test
	void 모르는_단계_코드나_필수값_누락은_400이다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		support.plan(operator, shipmentId, "LOADING", plan(Instant.now(), null, null)).andExpect(status().isBadRequest());
		support.plan(operator, shipmentId, "CARGO_READY", "{}").andExpect(status().isBadRequest());
		support.plan(operator, shipmentId, "CARGO_READY", "{\"plannedAt\":\"" + Instant.now() + "\",\"reasonCode\":\"LATE\"}")
			.andExpect(status().isBadRequest());
	}

	@Test
	void 출항을_되돌리면_BOOKED로_돌아가고_배정을_다시_바꿀_수_있다() throws Exception {
		long[] ids = support.approvedShipment(SHIPPER1, ETD);
		support.actual(operator, ids[0], "DEPARTURE", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(status().isOk());

		support.undo(operator, ids[0], "DEPARTURE", "{\"note\":\"다른 선적에 넣을 기록을 잘못 입력\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("BOOKED"))
			.andExpect(jsonPath("$.milestones[3].actualAt").doesNotExist())
			.andExpect(jsonPath("$.milestones[3].state").value("UPCOMING"))
			.andExpect(jsonPath("$.milestones[3].undoable").value(false));
		allocate(ids[1]).andExpect(status().isOk());

		mvc.perform(MockMvcRequestBuilders.get("/api/shipments/" + ids[0] + "/milestone-changes").header("Authorization", operator))
			.andExpect(jsonPath("$[0].changeType").value("UNDO"))
			.andExpect(jsonPath("$[0].afterAt").doesNotExist())
			.andExpect(jsonPath("$[0].beforeAt").exists())
			.andExpect(jsonPath("$[0].note").value("다른 선적에 넣을 기록을 잘못 입력"));
	}

	@Test
	void 가장_뒤_완료_단계가_아니거나_시스템_기록이거나_실제일이_없으면_되돌릴_수_없다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		String note = "{\"note\":\"되돌림\"}";
		support.actual(operator, shipmentId, "GATE_IN", actual(Instant.now().minusSeconds(120), null, null));
		support.actual(operator, shipmentId, "DEPARTURE", actual(Instant.now().minusSeconds(60), null, null))
			.andExpect(jsonPath("$.milestones[2].undoable").value(false))
			.andExpect(jsonPath("$.milestones[3].undoable").value(true));

		support.undo(operator, shipmentId, "GATE_IN", note)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_UNDO_NOT_ALLOWED"));
		support.undo(operator, shipmentId, "BOOKING_CONFIRMED", note)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_UNDO_NOT_ALLOWED"));
		support.undo(operator, shipmentId, "CARGO_READY", note)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MILESTONE_UNDO_NOT_ALLOWED"));
		support.undo(operator, shipmentId, "DEPARTURE", "{\"note\":\" \"}").andExpect(status().isBadRequest());
	}

	@Test
	void 마감을_바꾸면_바뀐_값마다_이력이_남고_이력은_최신순이다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		String body = "{\"docCutoffAt\":\"2026-12-08T08:00:00Z\",\"cargoCutoffAt\":\"2026-12-09T03:00:00Z\"}";

		support.cutoffs(operator, shipmentId, body)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.docCutoffAt").value("2026-12-08T08:00:00Z"))
			.andExpect(jsonPath("$.cargoCutoffAt").value("2026-12-09T03:00:00Z"));
		support.cutoffs(operator, shipmentId, body).andExpect(status().isOk());
		support.cutoffs(operator, shipmentId, "{\"docCutoffAt\":\"2026-12-08T08:00:00Z\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.cargoCutoffAt").doesNotExist());

		mvc.perform(MockMvcRequestBuilders.get("/api/shipments/" + shipmentId + "/milestone-changes").header("Authorization", operator))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(6))
			.andExpect(jsonPath("$[0].subject").value("CARGO_CUTOFF"))
			.andExpect(jsonPath("$[0].beforeAt").value("2026-12-09T03:00:00Z"))
			.andExpect(jsonPath("$[0].afterAt").doesNotExist())
			.andExpect(jsonPath("$[1].subject").value("CARGO_CUTOFF"))
			.andExpect(jsonPath("$[2].subject").value("DOC_CUTOFF"))
			.andExpect(jsonPath("$[2].changeType").value("PLAN"))
			.andExpect(jsonPath("$[2].source").value("MANUAL"))
			.andExpect(jsonPath("$[2].changedByRole").value("OPERATOR"))
			.andExpect(jsonPath("$[2].changedBy").isNumber());
	}

	@Test
	void 화주는_본인_선적만_조회하고_변경은_못_한다() throws Exception {
		long shipmentId = support.approvedShipment(SHIPPER1, ETD)[0];
		String shipper1 = bearer(mvc, SHIPPER1);
		String shipper2 = bearer(mvc, SHIPPER2);
		String changes = "/api/shipments/" + shipmentId + "/milestone-changes";

		mvc.perform(MockMvcRequestBuilders.get(changes).header("Authorization", shipper1)).andExpect(status().isOk());
		mvc.perform(MockMvcRequestBuilders.get(changes).header("Authorization", shipper2))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("SHIPMENT_NOT_FOUND"));
		mvc.perform(MockMvcRequestBuilders.get("/api/shipments/" + shipmentId).header("Authorization", shipper2))
			.andExpect(status().isNotFound());

		support.plan(shipper1, shipmentId, "ARRIVAL", plan(Instant.now(), "PORT_CONGESTION", null))
			.andExpect(status().isForbidden());
		support.actual(shipper1, shipmentId, "CARGO_READY", actual(Instant.now(), null, null))
			.andExpect(status().isForbidden());
		support.undo(shipper1, shipmentId, "CARGO_READY", "{\"note\":\"x\"}").andExpect(status().isForbidden());
		support.cutoffs(shipper1, shipmentId, "{}").andExpect(status().isForbidden());
		support.plan(operator, 999_999_999L, "ARRIVAL", plan(Instant.now(), null, null))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("SHIPMENT_NOT_FOUND"));
	}

	private String shipmentJson(long shipmentId) throws Exception {
		return mvc.perform(MockMvcRequestBuilders.get("/api/shipments/" + shipmentId).header("Authorization", operator))
			.andReturn().getResponse().getContentAsString();
	}

	private int changeCount(long shipmentId) throws Exception {
		return JsonPath.read(mvc.perform(MockMvcRequestBuilders.get("/api/shipments/" + shipmentId + "/milestone-changes")
			.header("Authorization", operator)).andReturn().getResponse().getContentAsString(), "$.length()");
	}

	private ResultActions allocate(long bookingId) throws Exception {
		return mvc.perform(put("/api/bookings/" + bookingId + "/allocations").header("Authorization", operator)
			.contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[]}"));
	}

	static String plan(Instant at, String reason, String note) {
		return "{\"plannedAt\":\"%s\",\"reasonCode\":%s,\"note\":%s}".formatted(at, json(reason), json(note));
	}

	static String actual(Instant at, String reason, String note) {
		return "{\"actualAt\":\"%s\",\"reasonCode\":%s,\"note\":%s}".formatted(at, json(reason), json(note));
	}

	private static String json(String value) {
		return value == null ? "null" : "\"" + value + "\"";
	}

}
