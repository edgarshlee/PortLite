package com.portlite.shipment;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** 선적 상세 GET은 선적 행과 마일스톤을 한 스냅샷에서 읽는다(리뷰 지적: 상태와 단계 불일치). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MilestoneReadConsistencyTests {

	@Autowired
	MockMvc mvc;

	@MockitoSpyBean
	ShipmentRepository shipments;

	@Test
	void 선적을_읽은_직후_도착이_커밋돼도_응답의_상태와_단계가_일치한다() throws Exception {
		ShipmentTestSupport support = new ShipmentTestSupport(mvc);
		String operator = bearer(mvc, OPERATOR);
		long shipmentId = support.approvedShipment(SHIPPER1, LocalDate.now(ZoneOffset.UTC).plusDays(10))[0];

		// 선적 행을 읽은 뒤, 마일스톤을 지연 로딩하기 전에 다른 트랜잭션이 도착을 기록하고 커밋한다
		// 리포지토리는 인터페이스 프록시라 callRealMethod 대신 스파이의 기본 응답(실제 빈 위임)을 부른다
		Answer<?> real = mockingDetails(shipments).getMockCreationSettings().getDefaultAnswer();
		doAnswer(invocation -> {
			Object found = real.answer(invocation);
			CompletableFuture.runAsync(() -> {
				try {
					support.actual(operator, shipmentId, "ARRIVAL",
							MilestoneApiTests.actual(Instant.now().minusSeconds(60), null, null))
						.andExpect(status().isOk());
				}
				catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}).get(10, TimeUnit.SECONDS);
			return found;
		}).when(shipments).findById(anyLong());

		String body = mvc.perform(get("/api/shipments/" + shipmentId).header("Authorization", operator))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("BOOKED");
		assertThat((String) JsonPath.read(body, "$.milestones[4].state")).isEqualTo("UPCOMING");
	}

}
