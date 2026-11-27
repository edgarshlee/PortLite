package com.portlite;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 데모 계정으로 로그인해 Authorization 헤더 값을 얻는다. */
public final class ApiTestSupport {

	public static final String SHIPPER1 = "shipper1@portlite.dev";

	public static final String SHIPPER2 = "shipper2@portlite.dev";

	public static final String OPERATOR = "operator@portlite.dev";

	private ApiTestSupport() {
	}

	public static String bearer(MockMvc mvc, String email) throws Exception {
		String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"portlite1!\"}".formatted(email)))
			.andReturn().getResponse().getContentAsString();
		return "Bearer " + JsonPath.read(body, "$.accessToken");
	}

}
