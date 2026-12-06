package com.ocnilentes.mediagenda.shared.security;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Checks the user behind every panel token against the database, so deactivating a user or
 * changing their role takes effect immediately instead of when the token expires.
 */
class PanelJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final PanelUserRepository userRepository;

    PanelJwtAuthenticationConverter(PanelUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        PanelUser user = userRepository.findById(jwt.getSubject())
                .filter(PanelUser::active)
                .orElseThrow(() -> new InvalidBearerTokenException("Panel user not found or inactive"));
        // Si el rol cambió, se obliga a iniciar sesión de nuevo para que el token refleje el rol actual.
        if (!user.role().name().equals(jwt.getClaimAsString(SecurityConfig.ROLE_CLAIM))) {
            throw new InvalidBearerTokenException("Panel user role changed");
        }
        return new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())),
                jwt.getSubject()
        );
    }
}
