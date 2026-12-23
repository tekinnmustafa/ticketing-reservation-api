package com.example.ticketing.common.security;

import com.example.ticketing.user.Role;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Supplies {@link CurrentUser} parameters from the verified token, so nothing else has to deal with JWT claims. */
class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == CurrentUser.class;
    }

    @Override
    public CurrentUser resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken authentication) {
            Jwt jwt = authentication.getToken();
            // TokenService puts both into every access token
            String userId = Objects.requireNonNull(jwt.getSubject());
            List<String> roles = Objects.requireNonNull(jwt.getClaimAsStringList(TokenClaims.ROLES));
            return new CurrentUser(
                    UUID.fromString(userId), roles.stream().map(Role::valueOf).collect(Collectors.toSet()));
        }
        throw new IllegalStateException("CurrentUser is only available on endpoints that require authentication");
    }
}
