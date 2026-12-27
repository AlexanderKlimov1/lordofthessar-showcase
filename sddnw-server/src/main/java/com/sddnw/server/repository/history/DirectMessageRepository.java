package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.DirectMessageEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Личные сообщения (22.12.2026): переписка двух записей, история — год. */
public interface DirectMessageRepository extends JpaRepository<DirectMessageEntity, Long> {

    /** Разговор двоих в обе стороны, свежие сверху — страница истории новоприбывшему. */
    @Query("SELECT m FROM DirectMessageEntity m WHERE (m.fromId = :me AND m.toId = :peer)"
            + " OR (m.fromId = :peer AND m.toId = :me) ORDER BY m.id DESC")
    List<DirectMessageEntity> conversation(@Param("me") UUID me, @Param("peer") UUID peer, Pageable page);

    /** Новые после названного идентификатора — «что нового» поллинга переписки. */
    @Query("SELECT m FROM DirectMessageEntity m WHERE ((m.fromId = :me AND m.toId = :peer)"
            + " OR (m.fromId = :peer AND m.toId = :me)) AND m.id > :after ORDER BY m.id ASC")
    List<DirectMessageEntity> conversationAfter(@Param("me") UUID me, @Param("peer") UUID peer,
                                                 @Param("after") Long after);

    /** Последняя реплика автора — тот же интервал против потока, что у общего чата. */
    Optional<DirectMessageEntity> findTop1ByFromIdOrderByIdDesc(UUID fromId);

    /** Сколько реплик уйдёт чисткой старше названного (год — SocialSeenStore.DM_DAYS). */
    long countByCreatedAtBefore(OffsetDateTime before);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByCreatedAtBefore(OffsetDateTime before);

    /** Удаление записи уносит её переписку с обеих сторон — политика обещает ВСЁ. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByFromIdOrToId(UUID fromId, UUID toId);
}
