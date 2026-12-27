package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.ChatMuteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Мьюты чата входной сцены (22.12.2026). */
public interface ChatMuteRepository extends JpaRepository<ChatMuteEntity, UUID> {

    List<ChatMuteEntity> findAllByOwnerId(UUID ownerId);

    Optional<ChatMuteEntity> findByOwnerIdAndMutedId(UUID ownerId, UUID mutedId);

    void deleteByOwnerIdAndMutedId(UUID ownerId, UUID mutedId);

    /** Удаление записи убирает и её мьюты, и чужие мьюты о ней. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByOwnerIdOrMutedId(UUID ownerId, UUID mutedId);
}
