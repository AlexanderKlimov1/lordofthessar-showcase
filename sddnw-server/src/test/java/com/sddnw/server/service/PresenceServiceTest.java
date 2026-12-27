package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Присутствие за столом: чтение чужой метрикой НЕ создаёт отметки (25.12.2026, жалоба
 * хозяина проекта «в сетевых партиях сейчас 12, когда никто не играет»): счётчик живой
 * сцены прежде спрашивал lastAction, а тот для часов нарочно ставит «сейчас» всякому
 * незнакомому — и опрос метрики дарил брошенным партиям свежее присутствие.
 */
class PresenceServiceTest {

    @Test
    @DisplayName("Спрошенный, но не действовавший — не «действовал недавно»; отметки чтение не ставит")
    void askingDoesNotCreatePresence() {
        PresenceService presence = new PresenceService();
        UUID stranger = UUID.randomUUID();
        // Незнакомец: ни lastAction, ни actedWithin не должны писать в карту — повторный
        // вопрос после первого всё так же «не действовал».
        assertThat(presence.actedWithin(stranger, Duration.ofMinutes(15))).isFalse();
        assertThat(presence.actedWithin(stranger, Duration.ofMinutes(15))).isFalse();

        presence.act(stranger);
        assertThat(presence.actedWithin(stranger, Duration.ofMinutes(15))).isTrue();
        assertThat(presence.actedWithin(stranger, Duration.ZERO)).isFalse();

        // Часам по-прежнему можно: их вопрос о незнакомце отдаёт «сейчас», не уронив ушедшего
        // в ту же минуту, — computeIfAbsent в lastAction остаётся нарочно.
        assertThat(presence.lastAction(UUID.randomUUID())).isNotNull();
    }
}
