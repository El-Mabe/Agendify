package com.ocnilentes.mediagenda.shared.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class PublicRateLimitFilterTest {

    private final FixedWindowRateLimiter limiter =
            new FixedWindowRateLimiter(1, Duration.ofMinutes(1), Clock.systemUTC());

    @Test
    void usesLastForwardedForEntryWhichTheProxyAdds() {
        PublicRateLimitFilter filter = filter(true);
        MockHttpServletRequest request = request("10.0.0.1");
        request.addHeader("X-Forwarded-For", "6.6.6.6, 190.1.2.3");

        assertEquals("190.1.2.3", filter.clientIp(request));
    }

    @Test
    void fallsBackToRemoteAddressWithoutHeader() {
        assertEquals("10.0.0.1", filter(true).clientIp(request("10.0.0.1")));
    }

    @Test
    void ignoresForwardedForWhenDisabled() {
        MockHttpServletRequest request = request("10.0.0.1");
        request.addHeader("X-Forwarded-For", "190.1.2.3");

        assertEquals("10.0.0.1", filter(false).clientIp(request));
    }

    private PublicRateLimitFilter filter(boolean useForwardedFor) {
        return new PublicRateLimitFilter(limiter, new PanelProperties.PublicLookup(1, null, useForwardedFor));
    }

    private static MockHttpServletRequest request(String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/public/orders/OC-1");
        request.setRemoteAddr(remoteAddress);
        return request;
    }
}
