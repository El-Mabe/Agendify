package com.ocnilentes.mediagenda.modules.auth.domain.model;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;

public record PanelUser(
        String id,
        String username,
        String passwordHash,
        String displayName,
        PanelRole role,
        Consultorio consultorio,
        boolean active
) {
}
