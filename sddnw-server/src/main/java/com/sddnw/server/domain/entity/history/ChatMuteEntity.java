package com.sddnw.server.domain.entity.history;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Мьют в чате входной сцены (22.12.2026, требование хозяина проекта): «опция замьютить
 * и размьютить игрока, чтобы не получать от него сообщения». Действует только на чат:
 * список игроков мьюта не прячет — мьют лечит шум, а не соседа. Снимается тем же
 * движением, что и ставится.
 */
@Entity
@Table(name = "chat_mute", uniqueConstraints = @UniqueConstraint(name = "uq_chat_mute",
        columnNames = {"owner_id", "muted_id"}))
public class ChatMuteEntity {

    @Id
    @GeneratedValue
    private UUID id;

    /** Кто замьютил: строка его личного списка. */
    private UUID ownerId;

    /** Кого замьютили. */
    private UUID mutedId;

    private OffsetDateTime createdAt = OffsetDateTime.now();

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(UUID ownerId) {
        this.ownerId = ownerId;
    }

    public UUID getMutedId() {
        return mutedId;
    }

    public void setMutedId(UUID mutedId) {
        this.mutedId = mutedId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
