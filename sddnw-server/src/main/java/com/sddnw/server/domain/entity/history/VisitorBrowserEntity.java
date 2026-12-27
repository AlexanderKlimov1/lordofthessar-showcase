package com.sddnw.server.domain.entity.history;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/**
 * Браузер посетителя — backlog-promo, пункт 63, миграция 163: строка браузера (User-Agent), по которой раздел
 * «Visitors» отличает людей от ботов. Одна строка на случайный номер браузера воронки; IP здесь нет.
 */
@Entity
@Table(name = "visitor_browser", indexes = @Index(name = "idx_visitor_browser_last_seen", columnList = "last_seen"))
public class VisitorBrowserEntity {

    /** Строка браузера длиннее не бывает у настоящих браузеров; хвост чужого мусора не храним. */
    public static final int USER_AGENT_LENGTH = 512;

    @Id
    @Column(name = "visitor", nullable = false, length = 40)
    private String visitor;

    /** Последняя присланная строка браузера; пусто — запрос пришёл без неё (так ходят простые роботы). */
    @Column(name = "user_agent", length = USER_AGENT_LENGTH)
    private String userAgent;

    @Column(name = "first_seen", nullable = false)
    private OffsetDateTime firstSeen;

    /** От него считается срок хранения — 180 дней после последнего визита. */
    @Column(name = "last_seen", nullable = false)
    private OffsetDateTime lastSeen;

    public String getVisitor() {
        return visitor;
    }

    public void setVisitor(String visitor) {
        this.visitor = visitor;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public OffsetDateTime getFirstSeen() {
        return firstSeen;
    }

    public void setFirstSeen(OffsetDateTime firstSeen) {
        this.firstSeen = firstSeen;
    }

    public OffsetDateTime getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(OffsetDateTime lastSeen) {
        this.lastSeen = lastSeen;
    }
}
