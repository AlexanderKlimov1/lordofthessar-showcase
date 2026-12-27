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
 * Сообщение чата входной сцены (22.12.2026): голос стартового экрана, где каждый онлайн
 * видит каждого онлайн. Живёт сутки — это разговор, а не архив; старшее убирает
 * {@code SocialRetentionService}, как журнал убирает {@code LogRetentionService}.
 * <p>
 * Идентификатор — СЧЁТЧИК, а не UUID: им клиент чата спрашивает «что нового после N»
 * ({@code ?after=}), и счётчик делает это одним сравнением чисел.
 * <p>
 * <b>Имя автора — снапшотом.</b> Запись можно удалить, а реплика в чате не должна
 * потерять говорящего: имя и роль пишутся в строку сообщения. Роль нужна для подписи
 * гостя: «Гость 4821» собирает клиент по роли записи.
 */
@Entity
@Table(name = "chat_message", indexes = @Index(name = "ix_chat_message_id", columnList = "id"))
public class ChatMessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private UUID accountId;

    private String authorName;

    private String authorRole;

    private String text;

    private OffsetDateTime createdAt = OffsetDateTime.now();

    public Long getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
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
