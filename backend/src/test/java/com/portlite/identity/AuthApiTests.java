package com.portlite.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthApiTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JwtEncoder encoder;

	@Test
	void 로그인에_성공하면_토큰과_사용자_정보를_반환한다() throws Exception {
		mvc.perform(login("shipper1@portlite.dev", "portlite1!"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.accessToken").isNotEmpty())
			.andExpect(jsonPath("$.user.role").value("SHIPPER"))
			.andExpect(jsonPath("$.user.companyName").value("한빛무역"));
	}

	@Test
	void 이메일은_대소문자와_앞뒤_공백을_구분하지_않는다() throws Exception {
		mvc.perform(login("  Operator@PortLite.dev ", "portlite1!"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.role").value("OPERATOR"));
	}

	@Test
	void 비밀번호가_틀리거나_없는_계정이면_같은_401을_반환한다() throws Exception {
		mvc.perform(login("shipper1@portlite.dev", "wrong"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.detail").value("이메일 또는 비밀번호가 올바르지 않습니다."));
		mvc.perform(login("nobody@portlite.dev", "portlite1!"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.detail").value("이메일 또는 비밀번호가 올바르지 않습니다."));
	}

	@Test
	void 필수값이_없으면_400을_반환한다() throws Exception {
		mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void 발급한_토큰으로_내_정보를_조회한다() throws Exception {
		String token = tokenOf("operator@portlite.dev");
		mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value("operator@portlite.dev"))
			.andExpect(jsonPath("$.role").value("OPERATOR"));
	}

	@Test
	void 토큰이_없으면_401() throws Exception {
		mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
	}

	@Test
	void 헬스체크는_토큰_없이_접근할_수_있다() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isOk());
	}

	@Test
	void 로그아웃_경로는_토큰_없이_접근할_수_없다() throws Exception {
		mvc.perform(get("/logout")).andExpect(status().isUnauthorized());
		mvc.perform(post("/logout")).andExpect(status().isUnauthorized());
	}

	@Test
	void 오류_경로는_직접_요청을_차단하고_내부_오류_디스패치를_처리한다() throws Exception {
		mvc.perform(get("/error")).andExpect(status().isUnauthorized());
		mvc.perform(get("/error").accept(MediaType.APPLICATION_JSON)
			.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
			.with(request -> {
				request.setDispatcherType(DispatcherType.ERROR);
				return request;
			}))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.status").value(404));
	}

	@Test
	void 만료된_토큰은_401() throws Exception {
		Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
		String expired = encode(encoder, JwtClaimsSet.builder()
			.issuer("portlite").subject("1").claim("role", "SHIPPER")
			.issuedAt(past).expiresAt(past.plus(1, ChronoUnit.HOURS)).build());
		mvc.perform(get("/api/me").header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
	}

	@Test
	void 다른_키로_서명한_토큰은_401() throws Exception {
		JwtEncoder other = new NimbusJwtEncoder(new ImmutableSecret<>(
				new SecretKeySpec("another-secret-another-secret-0123456789".getBytes(), "HmacSHA256")));
		String forged = encode(other, validClaims("1", "OPERATOR", "portlite"));
		mvc.perform(get("/api/me").header("Authorization", "Bearer " + forged)).andExpect(status().isUnauthorized());
	}

	@Test
	void 발급자가_다른_토큰은_401() throws Exception {
		String token = encode(encoder, validClaims("1", "OPERATOR", "someone-else"));
		mvc.perform(get("/api/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
	}

	private String tokenOf(String email) throws Exception {
		String body = mvc.perform(login(email, "portlite1!")).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.accessToken");
	}

	private static JwtClaimsSet validClaims(String subject, String role, String issuer) {
		Instant now = Instant.now();
		return JwtClaimsSet.builder().issuer(issuer).subject(subject).claim("role", role)
			.issuedAt(now).expiresAt(now.plus(1, ChronoUnit.HOURS)).build();
	}

	private static String encode(JwtEncoder encoder, JwtClaimsSet claims) {
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

	private static org.springframework.test.web.servlet.RequestBuilder login(String email, String password) {
		return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
	}

}
