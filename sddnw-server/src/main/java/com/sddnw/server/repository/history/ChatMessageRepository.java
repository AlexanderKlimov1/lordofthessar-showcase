package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.ChatMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Сообщения чата входной сцены (22.12.2026); идентификатор — счётчик, см. сущность. */
public interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, Long> {

    /** Новые после названного идентификатора — «что нового» поллинга чата. */
    List<ChatMessageEntity> findByIdGreaterThanOrderByIdAsc(Long id);

    /** Хвост ленты: последняя страница при первом входе в меню. */
    List<ChatMessageEntity> findTop50ByOrderByIdDesc();

    /** Последняя реплика автора — защита от потока: интервал между сообщениями. */
    Optional<ChatMessageEntity> findTop1ByAccountIdOrderByIdDesc(UUID accountId);

    /** Чистка старше суток ({@code SocialRetentionService}): разговор, а не архив. */
    long countByCreatedAtBefore(java.time.OffsetDateTime before);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByCreatedAtBefore(java.time.OffsetDateTime before);

    /** Реплики удалённой записи уходят с ней: политика конфиденциальности обещает ВСЁ. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    void deleteByAccountId(UUID accountId);
}
