package com.example.ticketing.common.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Runs after authentication, so the user is known, but before the body is read and any work is done. In particular,
 * rejected logins never reach the deliberately expensive password check.
 */
class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter rateLimiter;

    RateLimitInterceptor(RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            RateLimited rateLimited = method.getMethodAnnotation(RateLimited.class);
            if (rateLimited != null) {
                rateLimiter.consume(rateLimited.value(), clientOf(request, rateLimited.value()));
            }
        }
        return true;
    }

    private static String clientOf(HttpServletRequest request, RateLimitPolicy policy) {
        return switch (policy) {
            // Not X-Forwarded-For: with a header that anybody can set, everybody could get a new allowance
            case AUTHENTICATION -> request.getRemoteAddr();
            case RESERVATION -> request.getUserPrincipal().getName();
        };
    }
}
