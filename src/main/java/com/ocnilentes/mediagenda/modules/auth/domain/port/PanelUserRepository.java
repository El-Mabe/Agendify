package com.ocnilentes.mediagenda.modules.auth.domain.port;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import java.util.Optional;

public interface PanelUserRepository {

    Optional<PanelUser> findById(String id);

    Optional<PanelUser> findByUsername(String username);

    boolean existsByUsername(String username);

    PanelUser save(PanelUser user);
}
