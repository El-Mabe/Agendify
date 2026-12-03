package com.ocnilentes.mediagenda.shared.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits requests per client IP on the routes it is registered for (public lookup, login),
 * so order numbers or passwords cannot be guessed by brute force.
 */
public class ClientRateLimitFilter extends OncePerRequestFilter {

    private final FixedWindowRateLimiter limiter;
    private final boolean useForwardedFor;

    public ClientRateLimitFilter(FixedWindowRateLimiter limiter, boolean useForwardedFor) {
        this.limiter = limiter;
        this.useForwardedFor = useForwardedFor;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain
    ) throws ServletException, IOException {
        long retryAfter = limiter.tryAcquire(clientIp(request));
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            SecurityErrorWriter.write(
                    request,
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Too many requests. Try again in a moment."
            );
            return;
        }
        chain.doFilter(request, response);
    }

    String clientIp(HttpServletRequest request) {
        if (useForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (StringUtils.hasText(forwarded)) {
                // El proxy agrega la IP real al final; las anteriores las puede inventar el cliente.
                String[] entries = forwarded.split(",");
                String last = entries[entries.length - 1].trim();
                if (StringUtils.hasText(last)) {
                    return last;
                }
            }
        }
        return request.getRemoteAddr();
    }
}
