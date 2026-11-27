package com.portlite.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 도메인 규칙 위반. ProblemDetail 응답에 기계가 읽을 수 있는 {@code code}를 담는다. */
public class BusinessException extends ErrorResponseException {

	private final String code;

	public BusinessException(HttpStatus status, String code, String detail) {
		super(status, problem(status, code, detail), null);
		this.code = code;
	}

	public String getCode() {
		return code;
	}

	@Override
	public String getMessage() {
		return code + ": " + getBody().getDetail();
	}

	private static ProblemDetail problem(HttpStatus status, String code, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("code", code);
		return problem;
	}

}
