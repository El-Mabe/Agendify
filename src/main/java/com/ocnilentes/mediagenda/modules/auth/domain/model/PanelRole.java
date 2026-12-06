package com.ocnilentes.mediagenda.modules.auth.domain.model;

public enum PanelRole {
    SUPER_ADMIN,
    ADMIN,
    DOCTOR,
    RECEPTIONIST,
    ORDER_MANAGER;

    /**
     * Whether a user with this role may create or edit users with the target role.
     * SUPER_ADMIN manages everyone; ADMIN manages only staff roles.
     */
    public boolean canManage(PanelRole target) {
        return switch (this) {
            case SUPER_ADMIN -> true;
            case ADMIN -> target == DOCTOR || target == RECEPTIONIST || target == ORDER_MANAGER;
            default -> false;
        };
    }

    public boolean managesUsers() {
        return this == SUPER_ADMIN || this == ADMIN;
    }
}
