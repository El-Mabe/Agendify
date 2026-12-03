package com.ocnilentes.mediagenda.shared.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.time.Clock;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

@Configuration
public class SecurityConfig {

    public static final String ROLE_CLAIM = "role";

    private static final String LOGIN_ROUTE = "/api/v1/auth/login";
    private static final String PUBLIC_PREFIX = "/api/v1/public/";

    /**
     * Panel chain: JWT required except for login and the public lookup.
     */
    @Bean
    @Order(1)
    SecurityFilterChain panelSecurityFilterChain(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, exception) ->
                SecurityErrorWriter.unauthorized(request, response);
        AccessDeniedHandler deniedHandler = (request, response, exception) ->
                SecurityErrorWriter.forbidden(request, response);

        http
                .securityMatcher("/api/v1/auth/**", "/api/v1/panel/**", "/api/v1/public/**")
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, LOGIN_ROUTE).permitAll()
                        .requestMatchers(PUBLIC_PREFIX + "**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/panel/appointments", "/api/v1/panel/appointments/**")
                        .hasAnyRole("ADMIN", "RECEPTIONIST", "DOCTOR")
                        .requestMatchers("/api/v1/panel/appointments", "/api/v1/panel/appointments/**")
                        .hasAnyRole("ADMIN", "RECEPTIONIST")
                        .requestMatchers("/api/v1/panel/orders", "/api/v1/panel/orders/**")
                        .hasAnyRole("ADMIN", "ORDER_MANAGER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(panelBearerTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler));
        return http.build();
    }

    /**
     * Everything else (WhatsApp webhook, internal endpoints with their own token, legal pages,
     * health) keeps working as before, without Spring Security authentication.
     */
    @Bean
    @Order(2)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    FilterRegistrationBean<ClientRateLimitFilter> publicRateLimitFilter(PanelProperties properties) {
        PanelProperties.RateLimit rateLimit = properties.rateLimit();
        return rateLimitFilter(rateLimit.publicLookup(), rateLimit.useForwardedFor(), PUBLIC_PREFIX + "*");
    }

    @Bean
    FilterRegistrationBean<ClientRateLimitFilter> loginRateLimitFilter(PanelProperties properties) {
        PanelProperties.RateLimit rateLimit = properties.rateLimit();
        return rateLimitFilter(rateLimit.login(), rateLimit.useForwardedFor(), LOGIN_ROUTE);
    }

    private static FilterRegistrationBean<ClientRateLimitFilter> rateLimitFilter(
            PanelProperties.Limit limit,
            boolean useForwardedFor,
            String urlPattern
    ) {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(
                limit.maxRequests(),
                limit.window(),
                Clock.systemUTC()
        );
        FilterRegistrationBean<ClientRateLimitFilter> registration =
                new FilterRegistrationBean<>(new ClientRateLimitFilter(limiter, useForwardedFor));
        registration.addUrlPatterns(urlPattern);
        return registration;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    JwtEncoder jwtEncoder(JwtKeyProvider keyProvider) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(keyProvider.key()));
    }

    @Bean
    JwtDecoder jwtDecoder(JwtKeyProvider keyProvider, PanelProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(keyProvider.key())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.jwt().issuer()));
        return decoder;
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    // El front puede mandar un token vencido al login o a la consulta pública; ahí se ignora para no responder 401.
    private BearerTokenResolver panelBearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (path.equals(LOGIN_ROUTE) || path.startsWith(PUBLIC_PREFIX)) {
                return null;
            }
            return delegate.resolve(request);
        };
    }
}
