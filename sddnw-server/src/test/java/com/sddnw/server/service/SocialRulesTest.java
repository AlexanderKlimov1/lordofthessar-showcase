package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Онлайн-окно соцблока (22.12.2026, слово хозяина проекта: «совершивший действия не
 * более чем 3 минуты назад»). Формат давности («N минут назад») живёт на клиенте —
 * сервер отдаёт время, а надпись собирает экран читателя на его языке.
 */
class SocialRulesTest {

    @Test
    @DisplayName("Действие три минуты назад — ещё онлайн; старше — офлайн")
    void onlineWindowIsThreeMinutes() {
        OffsetDateTime now = OffsetDateTime.now();
        assertThat(SocialRules.online(now.minusMinutes(3).plusSeconds(5), now)).isTrue();
        assertThat(SocialRules.online(now.minusMinutes(3).minusSeconds(1), now)).isFalse();
        assertThat(SocialRules.online(null, now)).isFalse();
    }
}
