package com.ocnilentes.mediagenda.modules.auth.application;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class AuthService {

    static final String INVALID_CREDENTIALS = "Usuario o contraseña incorrectos.";
    static final String MISSING_CREDENTIALS = "Escribe el usuario y la contraseña.";
    static final String SESSION_INVALID = "Tu sesión expiró o no es válida. Inicia sesión de nuevo.";

    private final PanelUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    // Hash de relleno: se compara aunque el usuario no exista, para no revelar por tiempo qué usuarios existen.
    private final String dummyHash;

    public AuthService(
            PanelUserRepository userRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.dummyHash = passwordEncoder.encode("agendify-dummy-password");
    }

    public LoginResult login(String username, String password) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw ApiException.unprocessable(MISSING_CREDENTIALS);
        }
        Optional<PanelUser> user = userRepository.findByUsername(username.trim());
        String hash = user.map(PanelUser::passwordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(password, hash);
        if (user.isEmpty() || !matches || !user.get().active()) {
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }
        PanelUser found = user.get();
        return new LoginResult(tokenService.issue(found), found);
    }

    public PanelUser currentUser(String userId) {
        return userRepository.findById(userId)
                .filter(PanelUser::active)
                .orElseThrow(() -> ApiException.unauthorized(SESSION_INVALID));
    }

    public record LoginResult(String token, PanelUser user) {
    }
}
