package com.ocnilentes.mediagenda.shared.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ClientRateLimitFilterTest {

    @Test
    void blocksLoginAttemptsOverTheLimitWith429() throws Exception {
        ClientRateLimitFilter filter = filter(true);

        MockHttpServletResponse first = run(filter, "190.1.2.3");
        MockHttpServletResponse second = run(filter, "190.1.2.3");

        assertEquals(200, first.getStatus());
        assertEquals(429, second.getStatus());
        assertNotNull(second.getHeader("Retry-After"));
        assertTrue(second.getContentAsString().contains("\"code\":\"RATE_LIMITED\""));
        assertEquals(200, run(filter, "190.9.9.9").getStatus());
    }

    @Test
    void blockedRequestDoesNotReachTheController() throws Exception {
        ClientRateLimitFilter filter = filter(true);
        run(filter, "190.1.2.3");

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("10.0.0.1", "190.1.2.3"), new MockHttpServletResponse(), chain);

        assertNull(chain.getRequest());
    }

    @Test
    void usesLastForwardedForEntryWhichTheProxyAdds() {
        MockHttpServletRequest request = request("10.0.0.1", "6.6.6.6, 190.1.2.3");

        assertEquals("190.1.2.3", filter(true).clientIp(request));
    }

    @Test
    void fallsBackToRemoteAddressWithoutHeader() {
        assertEquals("10.0.0.1", filter(true).clientIp(request("10.0.0.1", null)));
    }

    @Test
    void ignoresForwardedForWhenDisabled() {
        assertEquals("10.0.0.1", filter(false).clientIp(request("10.0.0.1", "190.1.2.3")));
    }

    private static ClientRateLimitFilter filter(boolean useForwardedFor) {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(1, Duration.ofMinutes(1), Clock.systemUTC());
        return new ClientRateLimitFilter(limiter, useForwardedFor);
    }

    private static MockHttpServletResponse run(ClientRateLimitFilter filter, String clientIp) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("10.0.0.1", clientIp), response, new MockFilterChain());
        return response;
    }

    private static MockHttpServletRequest request(String remoteAddress, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setRemoteAddr(remoteAddress);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        return request;
    }
}
