package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Рабочие и учёные ИИ расчётом вариантов — {@link AiJobsRules} (24.10.2026). */
class AiJobsRulesTest {

    /**
     * Таблица колонии из {@code free} свободных: рабочий даёт {@code perWorker}, учёный — {@code perScientist},
     * а добыча сверх {@code tolerance} наполовину уходит в уборку (как на планете MOO II).
     */
    private static List<AiJobsRules.Output> colony(int free, int perWorker, int perScientist, int tolerance) {
        List<AiJobsRules.Output> table = new ArrayList<>();
        for (int scientists = 0; scientists <= free; scientists++) {
            int mined = (free - scientists) * perWorker;
            int pollution = Math.max(0, (mined - tolerance + 1) / 2);
            table.add(new AiJobsRules.Output(mined - pollution, scientists * perScientist));
        }
        return table;
    }

    @Test
    @DisplayName("Рабочие — на богатые недра, учёные — в колонию с лабораторией")
    void peopleGoWhereTheyGiveMore() {
        // Две колонии по четыре свободных: на первой очень богатые недра (8 с рабочего), на второй бедные (2), но
        // лаборатория (5 с учёного). Доля поровну раньше ставила бы по двое везде.
        List<List<AiJobsRules.Output>> tables = List.of(colony(4, 8, 3, 100), colony(4, 2, 5, 100));
        List<Integer> chosen = AiJobsRules.scientists(tables, List.of(2, 2), 50);
        assertTrue(chosen.get(0) < chosen.get(1), "на богатом мире учёных меньше: " + chosen);
        assertEquals(0, chosen.get(0), "на очень богатом мире все у станка: " + chosen);
        assertEquals(4, chosen.get(1), "на бедном с лабораторией все в лаборатории: " + chosen);
    }

    @Test
    @DisplayName("Рабочий, чья добыча уходит в уборку, идёт в лабораторию — а к станку встают на чистом мире")
    void pollutionSendsPeopleToTheLab() {
        // Две одинаковые колонии по шесть свободных, но вторая пачкает с первого рабочего (терпимость 0): половина её
        // добычи уходит в уборку. Рабочие должны уйти на чистый мир, учёные — на грязный.
        List<Integer> chosen = AiJobsRules.scientists(List.of(colony(6, 3, 3, 100), colony(6, 3, 3, 0)),
                List.of(3, 3), 50);
        assertTrue(chosen.get(1) > chosen.get(0), "на грязном мире учёных больше: " + chosen);
    }

    @Test
    @DisplayName("Устремление кренит империю: технолог держит больше учёных, чем промышленник")
    void objectiveTiltsTheEmpire() {
        List<List<AiJobsRules.Output>> tables = List.of(colony(8, 3, 3, 100), colony(8, 3, 3, 100));
        int technologist = AiJobsRules.scientists(tables, List.of(0, 0), 60).stream().mapToInt(Integer::intValue).sum();
        int industrialist = AiJobsRules.scientists(tables, List.of(0, 0), 30).stream().mapToInt(Integer::intValue).sum();
        assertTrue(technologist > industrialist, technologist + " против " + industrialist);
        assertTrue(industrialist > 0, "наука не брошена и у промышленника");
    }
}
