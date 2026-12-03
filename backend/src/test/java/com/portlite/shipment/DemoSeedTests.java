package com.portlite.shipment;

import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** V11 지연 데모 시드가 화면에 지연 세 종류를 바로 보여주는지 확인한다(plan.md 13장). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DemoSeedTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void 시드_선적은_ETA_지연_단계_OVERDUE_늦은_완료를_보여준다() throws Exception {
		// 시드는 마이그레이션에서 가장 먼저 만든 선적 두 건이다
		List<Long> ids = jdbc.queryForList("SELECT id FROM shipment ORDER BY id LIMIT 2", Long.class);
		String shipper = bearer(mvc, SHIPPER1);

		mvc.perform(get("/api/shipments/" + ids.get(0)).header("Authorization", shipper))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("BOOKED"))
			.andExpect(jsonPath("$.delayed").value(true))
			.andExpect(jsonPath("$.docCutoffAt").exists())
			.andExpect(jsonPath("$.milestones[1].state").value("OVERDUE"))
			.andExpect(jsonPath("$.milestones[1].reasonCode").value("SUPPLIER_DELAY"))
			.andExpect(jsonPath("$.milestones[3].state").value("UPCOMING"))
			.andExpect(jsonPath("$.milestones[4].reasonCode").value("PORT_CONGESTION"));
		mvc.perform(get("/api/shipments/" + ids.get(0) + "/milestone-changes").header("Authorization", shipper))
			.andExpect(jsonPath("$.length()").value(8))
			.andExpect(jsonPath("$[0].subject").value("ARRIVAL"));

		mvc.perform(get("/api/shipments/" + ids.get(1)).header("Authorization", shipper))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DEPARTED"))
			.andExpect(jsonPath("$.delayed").value(false))
			.andExpect(jsonPath("$.milestones[1].late").value(false))
			.andExpect(jsonPath("$.milestones[2].late").value(false))
			.andExpect(jsonPath("$.milestones[3].state").value("DONE"))
			.andExpect(jsonPath("$.milestones[3].late").value(true))
			.andExpect(jsonPath("$.milestones[3].undoable").value(true));
	}

}
