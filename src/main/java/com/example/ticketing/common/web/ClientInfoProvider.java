package com.example.ticketing.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
public class ClientInfoProvider {

    /**
     * Reads the address of the connection, not the {@code X-Forwarded-For} header, which any client can forge. Behind
     * a trusted proxy, set {@code server.forward-headers-strategy} and the container resolves the real address.
     */
    public ClientInfo current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return new ClientInfo(request.getRemoteAddr(), request.getHeader(HttpHeaders.USER_AGENT));
        }
        return ClientInfo.NONE;
    }
}
