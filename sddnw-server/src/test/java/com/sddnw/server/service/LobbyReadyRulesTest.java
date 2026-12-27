package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Сроки лобби — 20.12.2026, решение хозяина проекта ({@link LobbyReadyRules}): три минуты
 * на выбор, вопрос «нужно ли ещё время» и пятнадцать секунд на ответ, две минуты продления.
 */
class LobbyReadyRulesTest {

    private static final OffsetDateTime JOINED = OffsetDateTime.parse("2026-12-20T10:00:00+03:00");

    @Test
    @DisplayName("Вопрос приходит через три минуты после входа, не раньше")
    void asksAfterThreeMinutes() {
        assertFalse(LobbyReadyRules.shouldAsk(JOINED, null, null, JOINED.plusSeconds(179)));
        assertTrue(LobbyReadyRules.shouldAsk(JOINED, null, null, JOINED.plusSeconds(181)));
    }

    @Test
    @DisplayName("Продление «ещё две минуты» отодвигает вопрос на три минуты от своего конца")
    void extensionMovesTheDeadline() {
        OffsetDateTime grace = JOINED.plusSeconds(LobbyReadyRules.READY_SECONDS)
                .plusSeconds(LobbyReadyRules.EXTEND_SECONDS);
        assertFalse(LobbyReadyRules.shouldAsk(JOINED, grace, null, grace.minusSeconds(1)));
        assertTrue(LobbyReadyRules.shouldAsk(JOINED, grace, null,
                grace.plusSeconds(LobbyReadyRules.READY_SECONDS).plusSeconds(1)));
    }

    @Test
    @DisplayName("Пока вопрос висит, второй не приходит; молчание дольше пятнадцати секунд — срок вышел")
    void confirmExpiresInFifteenSeconds() {
        OffsetDateTime asked = JOINED.plusSeconds(LobbyReadyRules.READY_SECONDS);
        // Спросили — нового вопроса нет, ждём ответ.
        assertFalse(LobbyReadyRules.shouldAsk(JOINED, null, asked, asked.plusSeconds(10)));
        assertFalse(LobbyReadyRules.confirmExpired(asked, asked.plusSeconds(LobbyReadyRules.CONFIRM_SECONDS - 1)));
        assertTrue(LobbyReadyRules.confirmExpired(asked, asked.plusSeconds(LobbyReadyRules.CONFIRM_SECONDS + 1)));
        // Не спросили — и срока ответа нет.
        assertFalse(LobbyReadyRules.confirmExpired(null, JOINED.plusHours(1)));
    }

    @Test
    @DisplayName("Продление даёт ровно две минуты от ответа")
    void extensionIsTwoMinutes() {
        OffsetDateTime now = OffsetDateTime.parse("2026-12-20T12:34:56+03:00");
        assertEquals(now.plusSeconds(120), LobbyReadyRules.extendedUntil(now));
    }
}
