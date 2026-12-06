package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.AuthService;
import com.ocnilentes.mediagenda.modules.auth.application.PanelUserService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@PanelApi
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final PanelUserService userService;

    public AuthController(AuthService authService, PanelUserService userService) {
        this.authService = authService;
        this.userService = userService;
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

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal Jwt jwt, @RequestBody ChangePasswordRequest request) {
        userService.changeOwnPassword(jwt.getSubject(), request.currentPassword(), request.newPassword());
    }

    public record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record LoginResponse(String token, UserResponse user) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UserResponse(String id, String name, PanelRole role, Consultorio office) {
        static UserResponse from(PanelUser user) {
            Consultorio office = user.role() == PanelRole.DOCTOR ? user.consultorio() : null;
            return new UserResponse(user.id(), user.displayName(), user.role(), office);
        }
    }
}
