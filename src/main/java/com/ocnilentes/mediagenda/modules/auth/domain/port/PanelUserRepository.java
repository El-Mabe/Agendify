package com.ocnilentes.mediagenda.modules.auth.domain.port;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import java.util.List;
import java.util.Optional;

public interface PanelUserRepository {

    Optional<PanelUser> findById(String id);

    Optional<PanelUser> findByUsername(String username);

    boolean existsByUsername(String username);

    List<PanelUser> findAll();

    long countActiveByRole(PanelRole role);

    /** Inserts a new user or updates an existing one (same id). */
    PanelUser save(PanelUser user);
}
