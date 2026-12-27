package com.sddnw.server.service;

import java.util.ArrayList;
import java.util.List;

/**
 * Рабочие и учёные империи ИИ — расчётом вариантов, а не долей (24.10.2026, решение хозяина проекта: «ИИ не должен
 * руководствоваться дефолтной расстановкой колонистов, он должен просчитывать варианты развития, чтобы усилить свою
 * экономику»).
 * <p>
 * Прежде свободные от грядок жители каждой колонии делились постоянной долей устремления правителя (технолог —
 * 60 % в науку, промышленник — 30 %), не глядя ни на недра, ни на лаборатории, ни на грязь: рабочий на очень
 * бедном мире стоил столько же, сколько на очень богатом, а рабочий, вся добыча которого уходила в уборку, всё равно
 * ставился к станку.
 * <p>
 * Теперь у каждой колонии есть таблица: чистое производство (после уборки и прокорма) и наука при 0, 1, 2…
 * учёных — посчитанная теми же правилами, что считают колонию. Империя выбирает по колонии строку так, чтобы
 * {@code wP·ln(1 + P) + wR·ln(1 + R)} по сумме колоний была наибольшей, где {@code P} и {@code R} — производство и
 * наука всей империи, а веса — устремление правителя ({@code wR} — прежняя доля науки, {@code wP} — остальное).
 * <p>
 * Почему логарифм, а не сумма: при сумме с весами всё уходило бы в одно — выгоднее на единицу, значит всех туда.
 * Логарифм даёт убывающую отдачу, и империя держит обе ветви, как держала долей, но кладёт людей туда, где они дают
 * больше: рабочих — на богатые недра и чистые миры, учёных — в колонии с лабораториями и туда, где следующий
 * рабочий кормил бы одну уборку. Решается покоординатным подъёмом: колония за колонией берёт лучшую строку при
 * прочих неизменных, пока ничего не меняется, — {@code ln} вогнут, и подъём сходится за несколько проходов.
 */
public final class AiJobsRules {

    /** Сколько проходов по колониям самое большее — подъём сходится за два-три. */
    private static final int MAX_PASSES = 8;

    private AiJobsRules() {
    }

    /** Строка таблицы колонии: чистое производство и наука при таком числе учёных. */
    public record Output(Integer production, Integer research) {
    }

    /**
     * Сколько учёных поставить в каждой колонии.
     *
     * @param tables         по колонии — выработка при 0, 1, 2… учёных (остальные свободные — рабочие)
     * @param start          с какой строки начать в каждой колонии (прежняя расстановка) — от неё и считается подъём
     * @param sciencePercent вес науки, процентов (устремление правителя); остальное — вес производства
     * @return номер строки (= число учёных) по каждой колонии
     */
    public static List<Integer> scientists(List<List<Output>> tables, List<Integer> start, Integer sciencePercent) {
        int count = tables.size();
        List<Integer> chosen = new ArrayList<>(count);
        long production = 0;
        long research = 0;
        for (int index = 0; index < count; index++) {
            List<Output> table = tables.get(index);
            int row = Math.max(0, Math.min(table.size() - 1, start.get(index)));
            chosen.add(row);
            production += table.get(row).production();
            research += table.get(row).research();
        }
        double weightResearch = Math.max(1, Math.min(99, sciencePercent));
        double weightProduction = 100 - weightResearch;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            boolean moved = false;
            for (int index = 0; index < count; index++) {
                List<Output> table = tables.get(index);
                Output current = table.get(chosen.get(index));
                long otherProduction = production - current.production();
                long otherResearch = research - current.research();
                int best = chosen.get(index);
                double bestValue = value(otherProduction + current.production(), otherResearch + current.research(),
                        weightProduction, weightResearch);
                for (int row = 0; row < table.size(); row++) {
                    Output option = table.get(row);
                    double candidate = value(otherProduction + option.production(),
                            otherResearch + option.research(), weightProduction, weightResearch);
                    // Строго больше: при равенстве остаётся прежняя строка — расстановка не дёргается зря.
                    if (candidate > bestValue + 1e-9) {
                        best = row;
                        bestValue = candidate;
                    }
                }
                if (best != chosen.get(index)) {
                    Output picked = table.get(best);
                    production = otherProduction + picked.production();
                    research = otherResearch + picked.research();
                    chosen.set(index, best);
                    moved = true;
                }
            }
            if (!moved) {
                break;
            }
        }
        return chosen;
    }

    private static double value(long production, long research, double weightProduction, double weightResearch) {
        return weightProduction * Math.log1p(Math.max(0, production))
                + weightResearch * Math.log1p(Math.max(0, research));
    }
}
