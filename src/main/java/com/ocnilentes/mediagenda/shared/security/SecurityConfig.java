package com.ocnilentes.mediagenda.shared.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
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
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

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
    SecurityFilterChain panelSecurityFilterChain(
            HttpSecurity http,
            PanelUserRepository userRepository,
            PanelProperties properties
    ) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, exception) ->
                SecurityErrorWriter.unauthorized(request, response);
        AccessDeniedHandler deniedHandler = (request, response, exception) ->
                SecurityErrorWriter.forbidden(request, response);

        http
                .securityMatcher("/api/v1/auth/**", "/api/v1/panel/**", "/api/v1/public/**")
                // Answers the browser preflight (OPTIONS) before authentication, so it never gets a 401.
                .cors(cors -> cors.configurationSource(panelCorsConfigurationSource(properties.cors())))
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, LOGIN_ROUTE).permitAll()
                        .requestMatchers(PUBLIC_PREFIX + "**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/panel/appointments", "/api/v1/panel/appointments/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST", "DOCTOR")
                        .requestMatchers("/api/v1/panel/appointments", "/api/v1/panel/appointments/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST")
                        .requestMatchers("/api/v1/panel/patients", "/api/v1/panel/patients/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST")
                        .requestMatchers("/api/v1/panel/orders", "/api/v1/panel/orders/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "ORDER_MANAGER")
                        .requestMatchers("/api/v1/panel/users", "/api/v1/panel/users/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        // Quien gestiona órdenes consulta los vendedores para elegir la casilla; solo admins los editan.
                        .requestMatchers(HttpMethod.GET, "/api/v1/panel/sellers")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "ORDER_MANAGER")
                        .requestMatchers("/api/v1/panel/sellers", "/api/v1/panel/sellers/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        .requestMatchers("/api/v1/panel/reports", "/api/v1/panel/reports/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        // La doctora ve los bloqueos (de su consultorio); crear y quitar es de recepción y admins.
                        .requestMatchers(HttpMethod.GET, "/api/v1/panel/schedule-blocks", "/api/v1/panel/schedule-blocks/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST", "DOCTOR")
                        .requestMatchers("/api/v1/panel/schedule-blocks", "/api/v1/panel/schedule-blocks/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST")
                        // Horarios especiales por fecha: los mismos permisos que los bloqueos.
                        .requestMatchers(HttpMethod.GET, "/api/v1/panel/schedule-exceptions", "/api/v1/panel/schedule-exceptions/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST", "DOCTOR")
                        .requestMatchers("/api/v1/panel/schedule-exceptions", "/api/v1/panel/schedule-exceptions/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "RECEPTIONIST")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(panelBearerTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                new PanelJwtAuthenticationConverter(userRepository)))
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

    /**
     * The web panel (GitHub Pages) calls this API from another origin. Auth is a Bearer token, not
     * cookies, so credentials stay off. Retry-After is exposed for the 429 message.
     */
    static CorsConfigurationSource panelCorsConfigurationSource(PanelProperties.Cors cors) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(cors.allowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        configuration.setExposedHeaders(List.of("Retry-After"));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", configuration);
        return source;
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
