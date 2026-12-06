package com.ocnilentes.mediagenda.modules.auth.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "panel_users")
public class PanelUserJpaEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "username", length = 60, nullable = false)
    private String username;

    @Column(name = "password_hash", length = 100, nullable = false)
    private String passwordHash;

    @Column(name = "display_name", length = 120, nullable = false)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 20, nullable = false)
    private PanelRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "consultorio", length = 8)
    private Consultorio consultorio;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PanelUserJpaEntity() {
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    static PanelUserJpaEntity fromDomain(PanelUser user) {
        PanelUserJpaEntity entity = new PanelUserJpaEntity();
        entity.id = user.id();
        entity.username = user.username();
        entity.passwordHash = user.passwordHash();
        entity.displayName = user.displayName();
        entity.role = user.role();
        entity.consultorio = user.consultorio();
        entity.active = user.active();
        return entity;
    }

    PanelUserJpaEntity apply(PanelUser user) {
        username = user.username();
        passwordHash = user.passwordHash();
        displayName = user.displayName();
        role = user.role();
        consultorio = user.consultorio();
        active = user.active();
        return this;
    }

    PanelUser toDomain() {
        return new PanelUser(
                id, username, passwordHash, displayName, role, consultorio, active
        );
    }

    public String getId() {
        return id;
    }
}
