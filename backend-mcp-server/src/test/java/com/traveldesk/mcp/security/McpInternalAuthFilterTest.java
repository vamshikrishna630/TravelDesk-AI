package com.traveldesk.mcp.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class McpInternalAuthFilterTest {

    @Test
    void whenKeyUnconfigured_allowsRequests() throws Exception {
        McpInternalAuthFilter filter = new McpInternalAuthFilter("");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void whenKeyConfigured_allowsHealthAndValidKey_blocksMissingOrInvalid() throws Exception {
        McpInternalAuthFilter filter = new McpInternalAuthFilter("secret-internal-key");
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest health = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse healthRes = new MockHttpServletResponse();
        filter.doFilter(health, healthRes, chain);
        verify(chain).doFilter(health, healthRes);

        MockHttpServletRequest invalid = new MockHttpServletRequest("POST", "/mcp");
        invalid.addHeader(McpInternalAuthFilter.HEADER_NAME, "wrong");
        MockHttpServletResponse invalidRes = new MockHttpServletResponse();
        FilterChain blockedChain = mock(FilterChain.class);
        filter.doFilter(invalid, invalidRes, blockedChain);
        assertThat(invalidRes.getStatus()).isEqualTo(401);
        assertThat(invalidRes.getContentAsString()).contains("UNAUTHORIZED");
        verify(blockedChain, never()).doFilter(invalid, invalidRes);

        MockHttpServletRequest valid = new MockHttpServletRequest("POST", "/mcp");
        valid.addHeader(McpInternalAuthFilter.HEADER_NAME, "secret-internal-key");
        MockHttpServletResponse validRes = new MockHttpServletResponse();
        FilterChain allowedChain = mock(FilterChain.class);
        filter.doFilter(valid, validRes, allowedChain);
        verify(allowedChain).doFilter(valid, validRes);
    }
}
