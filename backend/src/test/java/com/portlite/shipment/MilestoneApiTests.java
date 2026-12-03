package com.portlite.shipment;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MockMvc;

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

}
