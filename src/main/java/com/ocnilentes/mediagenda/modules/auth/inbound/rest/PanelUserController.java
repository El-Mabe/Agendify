package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.PanelUserService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@PanelApi
@RestController
@RequestMapping("/api/v1/panel/users")
public class PanelUserController {

    private final PanelUserService service;

    public PanelUserController(PanelUserService service) {
        this.service = service;
    }

    @GetMapping
    public List<UserResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(jwt.getSubject()).stream().map(UserResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@AuthenticationPrincipal Jwt jwt, @RequestBody CreateUserRequest request) {
        return UserResponse.from(service.create(jwt.getSubject(), new PanelUserService.CreateCommand(
                request.username(),
                request.password(),
                request.name(),
                request.role(),
                request.office()
        )));
    }

    @PatchMapping("/{id}")
    public UserResponse update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id,
            @RequestBody UpdateUserRequest request
    ) {
        return UserResponse.from(service.update(jwt.getSubject(), id, new PanelUserService.UpdateCommand(
                request.name(),
                request.role(),
                request.office(),
                request.active()
        )));
    }

    @PostMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id,
            @RequestBody ResetPasswordRequest request
    ) {
        service.resetPassword(jwt.getSubject(), id, request.password());
    }

    public record CreateUserRequest(
            String username,
            String password,
            String name,
            PanelRole role,
            Consultorio office
    ) {
    }

    public record UpdateUserRequest(String name, PanelRole role, Consultorio office, Boolean active) {
    }

    public record ResetPasswordRequest(String password) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UserResponse(
            String id,
            String username,
            String name,
            PanelRole role,
            Consultorio office,
            boolean active
    ) {
        static UserResponse from(PanelUser user) {
            Consultorio office = user.role() == PanelRole.DOCTOR ? user.consultorio() : null;
            return new UserResponse(user.id(), user.username(), user.displayName(), user.role(), office, user.active());
        }
    }
}
