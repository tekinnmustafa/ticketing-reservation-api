package com.example.ticketing.common.error;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Builds the one error format of this API: an RFC 9457 problem with an additional {@code code} member. */
public final class ApiProblem {

    static final String CODE = "code";
    static final String ERRORS = "errors";

    private ApiProblem() {}

    public static ProblemDetail of(HttpStatusCode status, ErrorCode code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code);
        return problem;
    }
}
