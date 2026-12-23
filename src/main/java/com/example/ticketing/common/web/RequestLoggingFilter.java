package com.example.ticketing.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs every API request and gives it an id that appears in all of its log lines and in the response, so that a problem
 * reported by a client can be found in the logs. Runs before Spring Security, because rejected requests count as well.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";

    /** Also used in {@code logging.pattern.correlation}. */
    private static final String MDC_KEY = "requestId";

    private static final Logger LOG = LoggerFactory.getLogger(RequestLoggingFilter.class);

    /** Ids from outside end up in the logs, so they must not be able to forge log lines or flood them. */
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = requestIdOf(request);
        response.setHeader(HEADER, requestId);
        MDC.put(MDC_KEY, requestId);
        try {
            long start = System.nanoTime();
            chain.doFilter(request, response);
            logRequest(request, response, Duration.ofNanos(System.nanoTime() - start));
        } finally {
            // The thread goes back to the pool and must not take the id along
            MDC.remove(MDC_KEY);
        }
    }

    private static String requestIdOf(HttpServletRequest request) {
        String id = request.getHeader(HEADER);
        return id != null && SAFE_ID.matcher(id).matches()
                ? id
                : UUID.randomUUID().toString();
    }

    /** Without the query string, because search terms can be personal. */
    private static void logRequest(HttpServletRequest request, HttpServletResponse response, Duration duration) {
        if (request.getRequestURI().startsWith("/api/")) {
            LOG.info(
                    "{} {} -> {} in {} ms",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    duration.toMillis());
        }
    }
}
