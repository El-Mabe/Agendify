package com.ocnilentes.mediagenda.modules.auth.outbound.persistence;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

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
    public List<PanelUser> findAll() {
        return repository.findAll().stream()
                .map(PanelUserJpaEntity::toDomain)
                .sorted(Comparator.comparing(PanelUser::username))
                .toList();
    }

    @Override
    public long countActiveByRole(PanelRole role) {
        return repository.countByRoleAndActiveTrue(role);
    }

    @Override
    @Transactional
    public PanelUser save(PanelUser user) {
        // Se actualiza la entidad cargada para no perder created_at (merge de una entidad nueva lo dejaría nulo).
        PanelUserJpaEntity entity = repository.findById(user.id())
                .map(existing -> existing.apply(user))
                .orElseGet(() -> PanelUserJpaEntity.fromDomain(user));
        return repository.save(entity).toDomain();
    }
}
