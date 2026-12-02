package com.ocnilentes.mediagenda.modules.auth.outbound.persistence;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class JpaPanelUserRepository implements PanelUserRepository {

    private final SpringDataPanelUserRepository repository;

    public JpaPanelUserRepository(SpringDataPanelUserRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<PanelUser> findById(String id) {
        return repository.findById(id).map(PanelUserJpaEntity::toDomain);
    }

    @Override
    public Optional<PanelUser> findByUsername(String username) {
        return repository.findByUsernameIgnoreCase(username).map(PanelUserJpaEntity::toDomain);
    }

    @Override
    public boolean existsByUsername(String username) {
        return repository.existsByUsernameIgnoreCase(username);
    }

    @Override
    public PanelUser save(PanelUser user) {
        return repository.save(PanelUserJpaEntity.fromDomain(user)).toDomain();
    }
}
