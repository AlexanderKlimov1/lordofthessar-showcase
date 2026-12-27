package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.FriendEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Друзья записи — соцблок входной сцены (22.12.2026). */
public interface FriendRepository extends JpaRepository<FriendEntity, UUID> {

    List<FriendEntity> findAllByOwnerId(UUID ownerId);

    Optional<FriendEntity> findByOwnerIdAndFriendId(UUID ownerId, UUID friendId);

    void deleteByOwnerIdAndFriendId(UUID ownerId, UUID friendId);

    /** Удаление записи убирает и её список, и чужие строки о ней. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByOwnerIdOrFriendId(UUID ownerId, UUID friendId);
}
