package com.ocnilentes.mediagenda.modules.auth.outbound.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataPanelUserRepository extends JpaRepository<PanelUserJpaEntity, String> {

    Optional<PanelUserJpaEntity> findByUsernameIgnoreCase(String username);

    boolean existsByUsernameIgnoreCase(String username);
}
