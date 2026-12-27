package com.sddnw.server.domain.entity.history;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Задача или ошибка трекера {@code /issues} — 25.10.2026, решение хозяина проекта (миграция 165). Номер — сам ключ
 * строки: по нему задачу и называют («#42»). Автор — запись, имя показывается нынешнее.
 */
@Entity
@Table(name = "issue")
public class IssueEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    /** {@code BUG} или {@code TASK} ({@code IssueService.KINDS}). */
    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;

    /** Ожидаемый результат — что должно было случиться. */
    @Column(name = "expected", columnDefinition = "text")
    private String expected;

    /** Фактический результат — что случилось на деле. */
    @Column(name = "actual", columnDefinition = "text")
    private String actual;

    /** Приоритет ({@code IssueService.PRIORITIES}); пусто — ещё не разобрана. */
    @Column(name = "priority", length = 16)
    private String priority;

    /** Статус ({@code IssueService.STATUSES}). */
    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    /** Партия и ход, откуда задача заведена из игры; пусто — заведена на странице трекера. */
    @Column(name = "game_id")
    private UUID gameId;

    @Column(name = "turn")
    private Integer turn;

    @Column(name = "client_version", length = 64)
    private String clientVersion;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getExpected() {
        return expected;
    }

    public void setExpected(String expected) {
        this.expected = expected;
    }

    public String getActual() {
        return actual;
    }

    public void setActual(String actual) {
        this.actual = actual;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public UUID getAuthorId() {
        return authorId;
    }

    public void setAuthorId(UUID authorId) {
        this.authorId = authorId;
    }

    public UUID getGameId() {
        return gameId;
    }

    public void setGameId(UUID gameId) {
        this.gameId = gameId;
    }

    public Integer getTurn() {
        return turn;
    }

    public void setTurn(Integer turn) {
        this.turn = turn;
    }

    public String getClientVersion() {
        return clientVersion;
    }

    public void setClientVersion(String clientVersion) {
        this.clientVersion = clientVersion;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
