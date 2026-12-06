package com.ocnilentes.mediagenda.modules.auth.application;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Panel user management. SUPER_ADMIN manages everyone; ADMIN manages staff
 * (DOCTOR, RECEPTIONIST, ORDER_MANAGER) and never other admins.
 */
@Service
public class PanelUserService {

    static final int MIN_PASSWORD_LENGTH = 8;
    // BCrypt ignora lo que pase de 72 bytes.
    static final int MAX_PASSWORD_LENGTH = 72;
    static final int MAX_DISPLAY_NAME_LENGTH = 120;
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,60}");

    private final PanelUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public PanelUserService(PanelUserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<PanelUser> list(String actorId) {
        PanelUser actor = requireManager(actorId);
        return userRepository.findAll().stream()
                .filter(user -> user.id().equals(actor.id()) || actor.role().canManage(user.role()))
                .toList();
    }

    @Transactional
    public PanelUser create(String actorId, CreateCommand command) {
        PanelUser actor = requireManager(actorId);
        if (command.role() == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Role is required.");
        }
        requireCanManage(actor, command.role());

        String username = normalizeUsername(command.username());
        String displayName = validateDisplayName(command.name());
        validatePassword(command.password());
        Consultorio office = validateOffice(command.role(), command.office());
        if (userRepository.existsByUsername(username)) {
            throw ApiException.conflict("USERNAME_TAKEN", "That username is already in use.");
        }

        return userRepository.save(new PanelUser(
                UUID.randomUUID().toString(),
                username,
                passwordEncoder.encode(command.password()),
                displayName,
                command.role(),
                office,
                true
        ));
    }

    @Transactional
    public PanelUser update(String actorId, String userId, UpdateCommand command) {
        PanelUser actor = requireManager(actorId);
        PanelUser target = findManageable(actor, userId);

        PanelRole role = command.role() == null ? target.role() : command.role();
        boolean active = command.active() == null ? target.active() : command.active();
        if (target.id().equals(actor.id()) && (role != target.role() || !active)) {
            throw ApiException.unprocessable(
                    "CANNOT_CHANGE_OWN_ACCESS",
                    "You cannot change your own role or deactivate yourself."
            );
        }
        // Sobre sí mismo solo cambia el nombre (el rol ya se validó arriba); sobre otros, el nuevo rol debe ser gestionable.
        if (!target.id().equals(actor.id())) {
            requireCanManage(actor, role);
        }
        String displayName = command.name() == null ? target.displayName() : validateDisplayName(command.name());
        Consultorio office = validateOffice(
                role,
                command.office() != null ? command.office() : (role == PanelRole.DOCTOR ? target.consultorio() : null)
        );
        boolean losesSuperAdmin = target.role() == PanelRole.SUPER_ADMIN && target.active()
                && (role != PanelRole.SUPER_ADMIN || !active);
        if (losesSuperAdmin && userRepository.countActiveByRole(PanelRole.SUPER_ADMIN) <= 1) {
            throw ApiException.unprocessable(
                    "LAST_SUPER_ADMIN",
                    "There must always be at least one active super administrator."
            );
        }

        return userRepository.save(new PanelUser(
                target.id(),
                target.username(),
                target.passwordHash(),
                displayName,
                role,
                office,
                active
        ));
    }

    /** A manager sets a new password for another user. */
    @Transactional
    public void resetPassword(String actorId, String userId, String newPassword) {
        PanelUser actor = requireManager(actorId);
        PanelUser target = findManageable(actor, userId);
        validatePassword(newPassword);
        userRepository.save(withPassword(target, newPassword));
    }

    /** Any signed-in user changes their own password. */
    @Transactional
    public void changeOwnPassword(String actorId, String currentPassword, String newPassword) {
        PanelUser actor = requireActive(actorId);
        if (!StringUtils.hasText(currentPassword)
                || !passwordEncoder.matches(currentPassword, actor.passwordHash())) {
            throw ApiException.unprocessable("INVALID_CURRENT_PASSWORD", "The current password is incorrect.");
        }
        validatePassword(newPassword);
        userRepository.save(withPassword(actor, newPassword));
    }

    private PanelUser withPassword(PanelUser user, String password) {
        return new PanelUser(
                user.id(),
                user.username(),
                passwordEncoder.encode(password),
                user.displayName(),
                user.role(),
                user.consultorio(),
                user.active()
        );
    }

    private PanelUser requireActive(String actorId) {
        return userRepository.findById(actorId)
                .filter(PanelUser::active)
                .orElseThrow(() -> ApiException.unauthorized(
                        "SESSION_INVALID",
                        "Your session has expired or is invalid. Please sign in again."
                ));
    }

    private PanelUser requireManager(String actorId) {
        PanelUser actor = requireActive(actorId);
        if (!actor.role().managesUsers()) {
            throw forbidden();
        }
        return actor;
    }

    private PanelUser findManageable(PanelUser actor, String userId) {
        PanelUser target = StringUtils.hasText(userId)
                ? userRepository.findById(userId.trim()).orElse(null)
                : null;
        if (target == null || (!target.id().equals(actor.id()) && !actor.role().canManage(target.role()))) {
            // Un ADMIN no debe poder confirmar si existe un usuario que no puede gestionar.
            throw ApiException.notFound("USER_NOT_FOUND", "User not found.");
        }
        return target;
    }

    private static void requireCanManage(PanelUser actor, PanelRole role) {
        if (!actor.role().canManage(role)) {
            throw forbidden();
        }
    }

    private static ApiException forbidden() {
        return new ApiException(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "You do not have permission to perform this action."
        );
    }

    private static String normalizeUsername(String username) {
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(normalized).matches()) {
            throw ApiException.unprocessable(
                    "INVALID_USERNAME",
                    "Username must have 3 to 60 characters: letters, numbers, dots, dashes or underscores."
            );
        }
        return normalized;
    }

    private static String validateDisplayName(String name) {
        if (!StringUtils.hasText(name) || name.trim().length() > MAX_DISPLAY_NAME_LENGTH) {
            throw ApiException.unprocessable(
                    "INVALID_NAME",
                    "Name is required (max " + MAX_DISPLAY_NAME_LENGTH + " characters)."
            );
        }
        return name.trim();
    }

    private static void validatePassword(String password) {
        if (password == null
                || password.length() < MIN_PASSWORD_LENGTH
                || password.length() > MAX_PASSWORD_LENGTH) {
            throw ApiException.unprocessable(
                    "INVALID_PASSWORD",
                    "Password must have " + MIN_PASSWORD_LENGTH + " to " + MAX_PASSWORD_LENGTH + " characters."
            );
        }
    }

    private static Consultorio validateOffice(PanelRole role, Consultorio office) {
        if (role == PanelRole.DOCTOR) {
            if (office == null) {
                throw ApiException.unprocessable("OFFICE_REQUIRED", "A doctor must have an office (A or B).");
            }
            return office;
        }
        return null;
    }

    public record CreateCommand(
            String username,
            String password,
            String name,
            PanelRole role,
            Consultorio office
    ) {
    }

    /** Null fields are left unchanged. */
    public record UpdateCommand(String name, PanelRole role, Consultorio office, Boolean active) {
    }
}
