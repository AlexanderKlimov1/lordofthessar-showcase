package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Место здания по активному порядку стройки после прорыва — 22.10.2026, решение хозяина проекта
 * ({@link BuildOrderRules}).
 */
class BuildOrderRulesTest {

    private static final List<String> ORDER = List.of("a", "b", "x", "c", "d");

    @Test
    @DisplayName("Здание встаёт сразу за последней несделанной строкой порядка перед ним")
    void afterLastPendingEarlier() {
        BuildOrderRules.Placed placed = BuildOrderRules.place(ORDER, "a", List.of("b", "c", "d"), Set.of("x"));
        assertEquals(List.of("b", "x", "c", "d"), placed.queue());
        assertEquals(List.of("x"), placed.laid());
    }

    @Test
    @DisplayName("Место пропущено — здание встаёт вторым, сразу за текущей стройкой")
    void missedPlaceGoesSecond() {
        BuildOrderRules.Placed placed = BuildOrderRules.place(ORDER, "c", List.of("d", "SPY"), Set.of("x"));
        assertEquals(List.of("x", "d", "SPY"), placed.queue());
    }

    @Test
    @DisplayName("Предыдущая строка порядка на стапеле — здание первым в очередь")
    void earlierIsCurrent() {
        BuildOrderRules.Placed placed = BuildOrderRules.place(ORDER, "b", List.of("c"), Set.of("x"));
        assertEquals(List.of("x", "c"), placed.queue());
    }

    @Test
    @DisplayName("Уже заложенное и стоящее на стапеле второй раз не встаёт")
    void notTwice() {
        assertEquals(List.of(), BuildOrderRules.place(ORDER, "x", List.of("c"), Set.of("x")).laid());
        assertEquals(List.of(), BuildOrderRules.place(ORDER, "a", List.of("x"), Set.of("x")).laid());
    }

    @Test
    @DisplayName("Полная очередь здание не принимает: прежнее не вытесняется")
    void fullQueue() {
        List<String> full = List.of("q1", "q2", "q3", "q4", "q5", "q6", "q7", "q8", "q9", "q10");
        BuildOrderRules.Placed placed = BuildOrderRules.place(ORDER, "a", full, Set.of("x"));
        assertEquals(full, placed.queue());
        assertEquals(List.of(), placed.laid());
    }

    @Test
    @DisplayName("Два открытых здания встают каждое на своё место")
    void twoOpened() {
        BuildOrderRules.Placed placed = BuildOrderRules.place(List.of("a", "x", "b", "y"), "a", List.of("b"),
                Set.of("x", "y"));
        assertEquals(List.of("x", "b", "y"), placed.queue());
    }
}
