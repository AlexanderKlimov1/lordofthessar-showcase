package com.sddnw.server.service;

import java.util.Random;

/**
 * Броски шпионажа MOO II — п. 13 (22.10.2026, перенос оригинала; источник — руководство Orion2 Redone,
 * «Spying», и таблица патча 1.50 {@code PARAMETERS.CFG}, раздел «SPY BONUSES»).
 * <p>
 * Прежде агент копил очки, а контрразведка отнимала их по числу защитников: защита без бонусов строя обнулялась
 * совсем (демократия −1 при одном очке на агента), и три агента на защите не мешали красть каждый ход. В
 * оригинале очков нет — каждый ход у каждой цели два броска:
 * <ul>
 *   <li><b>операция</b>: нападающий и защитник бросают по 1–100; удача, если выпало 100 или
 *   {@code AR − DR ≥ T + DB − AB} (T: кража 80, саботаж 70);</li>
 *   <li><b>стычка шпионов</b>: тот же бросок, у защиты +20; разница {@code ≥ +80} — гибнет агент защиты,
 *   {@code ≤ −80} — пойман нападающий.</li>
 * </ul>
 * При равных силах кража удаётся примерно в трёх ходах из ста; пятеро агентов на защите (+10) делают её
 * редкостью, а десяток шпионов против пустой конторы — частой.
 */
public final class EspionageRules {

    /** Порог кражи технологии — {@code spy_roll_success_threshold steal = 80}. */
    public static final int STEAL_THRESHOLD = 80;

    /** Порог саботажа — 70 (руководство Orion2 Redone, таблица порогов). */
    public static final int SABOTAGE_THRESHOLD = 70;

    /** Порог операции с подставой — {@code steal_and_frame}, {@code sabotage_and_frame} = 90. */
    public static final int FRAME_THRESHOLD = 90;

    /** Прибавка затаившимся шпионам в стычке — «the attacker gets +20 if it chose HIDE». */
    public static final int HIDE_BONUS = 20;

    /** Прибавка защиты в стычке шпионов. */
    public static final int DUEL_DEFENDER_BONUS = 20;

    /** Разница стычки, на которой гибнет агент защиты (и, с обратным знаком, пойманный шпион). */
    public static final int DUEL_KILL = 80;

    /** Очков бонуса за единицу расовой стороны шпионажа и строя: «хорошие шпионы» оригинала дают +10. */
    public static final int POINTS_PER_RACE_STEP = 10;

    private EspionageRules() {
    }

    /**
     * Бонус от числа агентов — классическая формула: первые пять дают по +2, шестой–десятый по +1, дальше
     * каждая пара +1; 63 агента — +41, больше не бывает.
     */
    public static int agentsBonus(int agents) {
        int n = Math.max(0, Math.min(63, agents));
        int bonus = 2 * Math.min(n, 5) + Math.max(0, Math.min(n, 10) - 5);
        return bonus + Math.max(0, n - 10) / 2;
    }

    /**
     * Бонус нападения: шпионы у этой цели, раса (по +10 за ступень, «плохие шпионы» −10), подготовка от
     * изученного (нейросканер +10 и т. д.) и мастер шпионажа (+2…+18).
     */
    public static int attack(int spies, int raceSteps, int training, int spyMaster) {
        return agentsBonus(spies) + POINTS_PER_RACE_STEP * raceSteps + training + spyMaster;
    }

    /**
     * Бонус защиты: агенты на защите, раса, строй (диктатура +10, демократия −10), подготовка и лидеры
     * «Убийца» и «Телепат» (+2…+18). Работает и без агентов: шпиона ловят и пустой конторой, только реже.
     */
    public static int defence(int agents, int raceSteps, int governmentSteps, int training, int leaders) {
        return agentsBonus(agents) + POINTS_PER_RACE_STEP * (raceSteps + governmentSteps) + training + leaders;
    }

    /** Удалась ли операция: {@code AR = 100} или {@code AR − DR ≥ T + DB − AB}. */
    public static boolean succeeds(int attackRoll, int defenceRoll, int attack, int defence, int threshold) {
        return attackRoll == 100 || attackRoll - defenceRoll >= threshold + defence - attack;
    }

    /** Исход стычки шпионов. */
    public enum Duel { NONE, AGENT_KILLED, SPY_CAUGHT }

    public static Duel duel(int attackRoll, int defenceRoll, int attack, int defence) {
        int difference = (attackRoll + attack) - (defenceRoll + defence + DUEL_DEFENDER_BONUS);
        if (difference >= DUEL_KILL) {
            return Duel.AGENT_KILLED;
        }
        return difference <= -DUEL_KILL ? Duel.SPY_CAUGHT : Duel.NONE;
    }

    /** Бросок 1–100. */
    public static int roll(Random random) {
        return 1 + random.nextInt(100);
    }

    /**
     * Вероятность операции за ход в процентах — для подсказки игроку: перебор всех пар бросков, а не формула
     * руководства, чтобы число не могло разойтись с {@link #succeeds}.
     */
    public static int chancePercent(int attack, int defence, int threshold) {
        int hits = 0;
        for (int ar = 1; ar <= 100; ar++) {
            for (int dr = 1; dr <= 100; dr++) {
                if (succeeds(ar, dr, attack, defence, threshold)) {
                    hits++;
                }
            }
        }
        return Math.round(hits / 100f);
    }
}
