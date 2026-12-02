package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.AuthService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@PanelApi
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public LoginResponse login(@RequestBody LoginRequest request) {
        AuthService.LoginResult result = authService.login(request.username(), request.password());
        return new LoginResponse(result.token(), UserResponse.from(result.user()));
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return UserResponse.from(authService.currentUser(jwt.getSubject()));
    }

    // Los nombres JSON siguen el contrato del front (en español).
    public record LoginRequest(
            @JsonProperty("usuario") String username,
            @JsonProperty("contrasena") String password
    ) {
    }

    public record LoginResponse(
            String token,
            @JsonProperty("usuario") UserResponse user
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UserResponse(
            String id,
            @JsonProperty("nombre") String name,
            @JsonProperty("rol") PanelRole role,
            Consultorio consultorio
    ) {
        static UserResponse from(PanelUser user) {
            // Solo el DOCTOR lleva consultorio.
            Consultorio consultorio = user.role() == PanelRole.DOCTOR ? user.consultorio() : null;
            return new UserResponse(user.id(), user.displayName(), user.role(), consultorio);
        }
    }
}
