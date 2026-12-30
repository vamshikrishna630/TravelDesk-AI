package com.traveldesk.mcp.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Optional internal service-key filter protecting the Streamable HTTP /mcp endpoint.
 * Actuator health remains accessible for container readiness checks.
 */
@Component
public class McpInternalAuthFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-TravelDesk-Service-Key";

    private final String expectedApiKey;

    public McpInternalAuthFilter(@Value("${traveldesk.mcp.internal-api-key:}") String expectedApiKey) {
        this.expectedApiKey = expectedApiKey != null ? expectedApiKey.trim() : "";
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (expectedApiKey.isEmpty()) {
            return true;
        }
        String path = request.getRequestURI();
        return path.startsWith("/actuator/health") || path.startsWith("/actuator/info");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(HEADER_NAME);
        if (provided == null || !constantTimeEquals(expectedApiKey, provided.trim())) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"message\":\"Invalid or missing internal service key\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
