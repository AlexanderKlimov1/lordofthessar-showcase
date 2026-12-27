package com.sddnw.server.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Броски шпионажа MOO II — {@link EspionageRules}. */
class EspionageRulesTest {

    @Test
    void agentsBonusFollowsTheClassicFormula() {
        assertThat(EspionageRules.agentsBonus(0)).isZero();
        assertThat(EspionageRules.agentsBonus(3)).isEqualTo(6);
        assertThat(EspionageRules.agentsBonus(5)).isEqualTo(10);
        assertThat(EspionageRules.agentsBonus(10)).isEqualTo(15);
        assertThat(EspionageRules.agentsBonus(11)).isEqualTo(15);
        assertThat(EspionageRules.agentsBonus(63)).isEqualTo(41);
        assertThat(EspionageRules.agentsBonus(100)).isEqualTo(41);
    }

    @Test
    void theftIsRareAgainstEqualForces() {
        // Равные силы: удача — около трёх ходов из ста, а не каждый ход.
        assertThat(EspionageRules.chancePercent(6, 6, EspionageRules.STEAL_THRESHOLD)).isEqualTo(3);
        // Три шпиона против трёх агентов на защите при демократии (−10): защита не обнуляется.
        int defence = EspionageRules.defence(3, 0, -1, 0, 0);
        assertThat(defence).isEqualTo(-4);
        assertThat(EspionageRules.chancePercent(EspionageRules.attack(3, 0, 0, 0), defence,
                EspionageRules.STEAL_THRESHOLD)).isLessThan(10);
        // Самое меньшее — один ход из ста: сотня на кости удаётся всегда.
        assertThat(EspionageRules.chancePercent(0, 200, EspionageRules.STEAL_THRESHOLD)).isEqualTo(1);
    }

    @Test
    void sabotageIsEasierThanTheft() {
        assertThat(EspionageRules.chancePercent(10, 10, EspionageRules.SABOTAGE_THRESHOLD))
                .isGreaterThan(EspionageRules.chancePercent(10, 10, EspionageRules.STEAL_THRESHOLD));
    }

    @Test
    void framingIsHarderThanPlainOperations() {
        assertThat(EspionageRules.chancePercent(20, 10, EspionageRules.FRAME_THRESHOLD))
                .isLessThan(EspionageRules.chancePercent(20, 10, EspionageRules.STEAL_THRESHOLD));
    }

    @Test
    void hidingSpySurvivesTheDuelBetter() {
        // Без прибавки шпион попался бы, с прибавкой «затаиться» (+20) — уже нет.
        assertThat(EspionageRules.duel(1, 70, 0, 0)).isEqualTo(EspionageRules.Duel.SPY_CAUGHT);
        assertThat(EspionageRules.duel(1, 70, EspionageRules.HIDE_BONUS, 0)).isEqualTo(EspionageRules.Duel.NONE);
    }

    @Test
    void duelKillsOnlyOnALargeMargin() {
        assertThat(EspionageRules.duel(100, 1, 10, 0)).isEqualTo(EspionageRules.Duel.AGENT_KILLED);
        assertThat(EspionageRules.duel(1, 70, 0, 0)).isEqualTo(EspionageRules.Duel.SPY_CAUGHT);
        assertThat(EspionageRules.duel(50, 50, 0, 0)).isEqualTo(EspionageRules.Duel.NONE);
    }
}
