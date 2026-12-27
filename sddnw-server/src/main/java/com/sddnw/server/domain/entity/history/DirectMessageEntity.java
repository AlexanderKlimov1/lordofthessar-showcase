package com.sddnw.server.domain.entity.history;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Index;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Личное сообщение игроку (22.12.2026, требование хозяина проекта): правый щелчок по
 * строке списка соцблока открывает переписку — реплика адресована одному, и видят её
 * только двое. История живёт ГОД ({@code SocialSeenStore.DM_DAYS}): вернувшийся через
 * месяц должен видеть, о чём говорили, — общий чат, в отличие от лички, живёт сутки.
 * <p>
 * Имя автора — снапшотом (запись можно удалить, реплика не теряет говорящего); роль —
 * для подписи гостя: «Гость 4821» собирает клиент по роли записи.
 */
@Entity
@Table(name = "direct_message", indexes = @Index(name = "ix_direct_message_id", columnList = "id"))
public class DirectMessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private UUID fromId;

    private UUID toId;

    private String authorName;

    private String authorRole;

    private String text;

    private OffsetDateTime createdAt = OffsetDateTime.now();

    public Long getId() {
        return id;
    }

    public UUID getFromId() {
        return fromId;
    }

    public void setFromId(UUID fromId) {
        this.fromId = fromId;
    }

    public UUID getToId() {
        return toId;
    }

    public void setToId(UUID toId) {
        this.toId = toId;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }

    public String getAuthorRole() {
        return authorRole;
    }

    public void setAuthorRole(String authorRole) {
        this.authorRole = authorRole;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
