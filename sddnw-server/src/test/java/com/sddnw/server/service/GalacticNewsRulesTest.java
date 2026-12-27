package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Галактические новости (GNN) — когда выходит выпуск и как расставлен рейтинг. */
class GalacticNewsRulesTest {

    @Test
    @DisplayName("Выпуск выходит раз в двадцать ходов — в случайный ход отрезка, и не раньше десятого хода")
    void oncePerBlock() {
        for (long seed : new long[] {1L, 42L, 4242L, 909099L}) {
            for (int block = 1; block < 10; block++) {
                int from = block * GalacticNewsRules.BLOCK + 1;
                long aired = IntStream.range(from, from + GalacticNewsRules.BLOCK)
                        .filter(turn -> GalacticNewsRules.airs(seed, turn)).count();
                assertEquals(1, aired, "зерно " + seed + ", отрезок " + block);
            }
            for (int turn = 1; turn < GalacticNewsRules.FIRST_TURN; turn++) {
                assertFalse(GalacticNewsRules.airs(seed, turn), "в первые ходы новостей нет: " + turn);
            }
        }
    }

    @Test
    @DisplayName("Партия с тем же зерном выпускает новости в те же ходы, а с другим — в другие")
    void repeatable() {
        List<Integer> first = IntStream.range(1, 400).filter(turn -> GalacticNewsRules.airs(7L, turn)).boxed().toList();
        List<Integer> again = IntStream.range(1, 400).filter(turn -> GalacticNewsRules.airs(7L, turn)).boxed().toList();
        List<Integer> other = IntStream.range(1, 400).filter(turn -> GalacticNewsRules.airs(8L, turn)).boxed().toList();
        assertEquals(first, again);
        assertTrue(!first.equals(other), "разные зёрна — разные ходы выпусков");
    }

    @Test
    @DisplayName("Рейтинг — по убыванию, равные — по месту за столом, проценты от первого")
    void ranking() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        List<GalacticNewsRules.Place> places = GalacticNewsRules.rank(List.of(
                new GalacticNewsRules.Entry(a, 50, 2),
                new GalacticNewsRules.Entry(b, 200, 1),
                new GalacticNewsRules.Entry(c, 50, 0)));
        assertEquals(List.of(b, c, a), places.stream().map(GalacticNewsRules.Place::playerId).toList());
        assertEquals(List.of(100, 25, 25), places.stream().map(GalacticNewsRules.Place::percentOfLeader).toList());
    }
}
