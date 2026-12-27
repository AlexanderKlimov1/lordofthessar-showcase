package com.sddnw.server.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Галактические новости (GNN) — решение хозяина проекта 22.10.2026: сцена оригинала, которая выходит сама
 * «случайно, примерно раз в 20 ходов».
 * <p>
 * <b>Когда.</b> Ходы делятся на отрезки по {@link #BLOCK}, и в каждом отрезке выпуск выходит ОДИН раз — в ход,
 * разыгранный от зерна партии и номера отрезка. Так выходит «случайно, но раз в двадцать ходов»: не бывает
 * ни трёх выпусков подряд, ни полусотни ходов тишины, и хранить номер прошлого выпуска негде и незачем —
 * партия с тем же зерном выпускает новости в те же ходы. Первые {@link #FIRST_TURN} ходов новостей нет:
 * рассказывать ещё не о чем.
 * <p>
 * <b>Что.</b> Четыре рейтинга оригинала (`EVENTMSE.LBX`: «Current rankings of empire production», «The census
 * rankings of empire populations», «Current leaders of advanced technology», «Current ranking of space fleet
 * strengths») — в выпуске один, по жребию, — и заголовки о том, что случилось в галактике за отрезок.
 */
public final class GalacticNewsRules {

    /** Отрезок ходов, в котором выходит один выпуск. */
    public static final int BLOCK = 20;

    /** Раньше этого хода новостей нет. */
    public static final int FIRST_TURN = 10;

    /** Сколько заставок у выпуска — строки оригинала («You are tuned to GNN…» и ещё три). */
    public static final int OPENINGS = 4;

    /** Сколько заголовков в выпуске, не считая рейтинга. */
    public static final int HEADLINES = 3;

    /** Рейтинги оригинала. */
    public enum Ranking { PRODUCTION, POPULATION, TECHNOLOGY, FLEET }

    private GalacticNewsRules() {
    }

    /** Выходит ли выпуск в этот ход: один раз в каждом отрезке, в ход, разыгранный от зерна. */
    public static boolean airs(long seed, int turn) {
        if (turn < FIRST_TURN) {
            return false;
        }
        int block = (turn - 1) / BLOCK;
        int slot = new Random(seed * 61L + block * 67L).nextInt(BLOCK);
        return (turn - 1) % BLOCK == slot;
    }

    /** Заставка выпуска — номер строки оригинала. */
    public static int opening(long seed, int turn) {
        return new Random(seed * 71L + turn * 73L).nextInt(OPENINGS);
    }

    /** Какой рейтинг в этом выпуске. */
    public static Ranking ranking(long seed, int turn) {
        Ranking[] all = Ranking.values();
        return all[new Random(seed * 79L + turn * 83L).nextInt(all.length)];
    }

    /** Место в рейтинге: чьё, какое число и сколько это процентов от первого. */
    public record Place(UUID playerId, long value, int percentOfLeader) {
    }

    /** Строка рейтинга до расстановки: империя, её число и место за столом (при равенстве выше — меньшее место). */
    public record Entry(UUID playerId, long value, int slot) {
    }

    /**
     * Расстановка по убыванию; при равенстве — по месту за столом, а не по случайному идентификатору:
     * партия обязана повторяться. Проценты — от первого, и у первого их сто (ноль — если у всех ноль).
     */
    public static List<Place> rank(List<Entry> entries) {
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparingLong(Entry::value).reversed().thenComparingInt(Entry::slot));
        long leader = sorted.isEmpty() ? 0 : Math.max(0, sorted.get(0).value());
        return sorted.stream()
                .map(entry -> new Place(entry.playerId(), entry.value(),
                        leader <= 0 ? 0 : (int) Math.round(100.0 * Math.max(0, entry.value()) / leader)))
                .toList();
    }
}
