package com.portlite.quote;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.SHIPPER2;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import com.jayway.jsonpath.JsonPath;
import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class QuoteApiTests {

	static final LocalDate ETD = LocalDate.now(ZoneOffset.UTC).plusDays(10);

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void FCL_견적을_발행하고_통화별_합계를_보여준다() throws Exception {
		Instant before = Instant.now();
		String body = createQuote(SHIPPER1, fcl("KRPUS", "USLAX", "{\"containerType\":\"40HC\",\"quantity\":2},{\"containerType\":\"20GP\",\"quantity\":1}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("ISSUED"))
			.andExpect(jsonPath("$.transitDays").value(14))
			.andExpect(jsonPath("$.lines", hasSize(9)))
			.andExpect(jsonPath("$.lines[0].code").value("OFR"))
			.andExpect(jsonPath("$.lines[0].amount").value("5400.00"))
			.andExpect(jsonPath("$.totals[0].currency").value("USD"))
			.andExpect(jsonPath("$.totals[0].amount").value("9210.00"))
			.andExpect(jsonPath("$.totals[1].currency").value("KRW"))
			.andExpect(jsonPath("$.totals[1].amount").value("620000"))
			.andReturn().getResponse().getContentAsString();

		Instant validUntil = Instant.parse(JsonPath.read(body, "$.validUntil"));
		assertThat(validUntil).isBetween(before.plus(Duration.ofDays(7)), Instant.now().plus(Duration.ofDays(7)));
	}

	@Test
	void LCL_견적은_RT로_계산한다() throws Exception {
		createQuote(SHIPPER1, """
				{"pol":"KRPUS","pod":"USLAX","mode":"LCL","cbm":2.5,"weightKg":3200,"etd":"%s"}""".formatted(ETD))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.transitDays").value(18))
			.andExpect(jsonPath("$.lines[0].quantity").value("3.2"))
			.andExpect(jsonPath("$.totals[0].amount").value("304.00"))
			.andExpect(jsonPath("$.totals[1].amount").value("130000"));
	}

	@Test
	void 운임이_없는_컨테이너_타입은_422() throws Exception {
		createQuote(SHIPPER1, fcl("KRINC", "CNSHA", "{\"containerType\":\"40HC\",\"quantity\":1}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("RATE_NOT_FOUND"));
	}

	@Test
	void 잘못된_요청은_400과_오류_코드를_반환한다() throws Exception {
		String container = "{\"containerType\":\"20GP\",\"quantity\":1}";
		createQuote(SHIPPER1, fcl("KRPUS", "KRPUS", container)).andExpect(jsonPath("$.code").value("INVALID_ROUTE"));
		createQuote(SHIPPER1, fcl("KRPUS", "JPTYO", container)).andExpect(jsonPath("$.code").value("UNKNOWN_PORT"));
		createQuote(SHIPPER1, """
				{"pol":"KRPUS","pod":"USLAX","mode":"FCL","containers":[%s],"etd":"%s"}"""
			.formatted(container, LocalDate.now(ZoneOffset.UTC)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ETD"));
		createQuote(SHIPPER1, """
				{"pol":"KRPUS","pod":"USLAX","mode":"FCL","containers":[%s,%s],"etd":"%s"}""".formatted(container, container, ETD))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CARGO"));
		createQuote(SHIPPER1, """
				{"pol":"KRPUS","pod":"USLAX","mode":"LCL","cbm":1,"etd":"%s"}""".formatted(ETD))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CARGO"));
		createQuote(SHIPPER1, fcl("KRPUS", "USLAX", "{\"containerType\":\"45HC\",\"quantity\":1}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void 운임_만료가_7일보다_빠르면_만료일_다음날_0시까지_유효하다() throws Exception {
		LocalDate validTo = LocalDate.now(ZoneOffset.UTC).plusDays(3);
		// 이 테스트 전용 항로
		jdbc.update("""
				INSERT INTO rate_card (pol, pod, mode, container_type, basis, amount, currency, transit_days, valid_from, valid_to)
				VALUES ('KRINC', 'SGSIN', 'FCL', '20GP', 'PER_CONTAINER', 500, 'USD', 6, ?, ?)""",
				LocalDate.now(ZoneOffset.UTC), validTo);

		createQuote(SHIPPER1, """
				{"pol":"KRINC","pod":"SGSIN","mode":"FCL","containers":[{"containerType":"20GP","quantity":1}],"etd":"%s"}"""
			.formatted(validTo))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.validUntil").value(validTo.plusDays(1) + "T00:00:00Z"));
	}

	@Test
	void 화주는_본인_견적만_보고_운영자는_전체를_본다() throws Exception {
		String body = createQuote(SHIPPER1, fcl("KRPUS", "SGSIN", "{\"containerType\":\"20GP\",\"quantity\":1}"))
			.andReturn().getResponse().getContentAsString();
		int id = JsonPath.read(body, "$.id");

		mvc.perform(get("/api/quotes/" + id).header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/quotes").header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(jsonPath("$[*].id", not(hasItem(id))));
		mvc.perform(get("/api/quotes/" + id).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(status().isOk());
		mvc.perform(get("/api/quotes/" + id).header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk());
		mvc.perform(get("/api/quotes").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(jsonPath("$[*].id", hasItem(id)));
	}

	@Test
	void 발급한_토큰으로_화주만_견적을_발행할_수_있다() throws Exception {
		String quote = fcl("KRPUS", "USLAX", "{\"containerType\":\"20GP\",\"quantity\":1}");
		createQuote(SHIPPER1, quote).andExpect(status().isCreated());
		createQuote(OPERATOR, quote).andExpect(status().isForbidden());
		mvc.perform(get("/api/quotes")).andExpect(status().isUnauthorized());
	}

	@Test
	void 항구_목록을_조회한다() throws Exception {
		mvc.perform(get("/api/ports").header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].code", hasItem("KRPUS")));
	}

	private ResultActions createQuote(String email, String json) throws Exception {
		return mvc.perform(post("/api/quotes").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private static String fcl(String pol, String pod, String containers) {
		return """
				{"pol":"%s","pod":"%s","mode":"FCL","containers":[%s],"etd":"%s"}""".formatted(pol, pod, containers, ETD);
	}

}
