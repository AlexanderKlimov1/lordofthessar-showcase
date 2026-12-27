package com.sddnw.server.domain.entity.history;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Друзья записи — соцблок входной сцены (22.12.2026, требование хозяина проекта:
 * «должно быть добавление в друзья»).
 * <p>
 * <b>Односторонняя подписка, без подтверждения.</b> Хозяин проекта описал добавление
 * одним движением и не описал подтверждения: «друзья» здесь — личный список, а не
 * договор двух сторон. От этого не теряется ни одна вещь, ради которой список нужен:
 * друзья стоят сверху во вкладках, их видно офлайн, их выделяет чат.
 */
@Entity
@Table(name = "friend", uniqueConstraints = @UniqueConstraint(name = "uq_friend",
        columnNames = {"owner_id", "friend_id"}))
public class FriendEntity {

    @Id
    @GeneratedValue
    private UUID id;

    /** Чей это список друзей. */
    private UUID ownerId;

    /** Кого добавили. */
    private UUID friendId;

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

    public UUID getFriendId() {
        return friendId;
    }

    public void setFriendId(UUID friendId) {
        this.friendId = friendId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
