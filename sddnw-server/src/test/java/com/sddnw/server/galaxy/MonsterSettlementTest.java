package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.PlanetSize;
import com.sddnw.server.domain.enums.SpaceMonster;
import com.sddnw.server.service.PopulationCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Страж живёт только у особой звезды (30.12.2026, баг-репорт хозяина: скаут встретил его у
 * случайной планеты — Chara рядом с Thessar, обе в жребии одной партии). Сила его такова, что
 * случайная встреча — не приключение, а приговор партии; в оригинале он сторожит единственную
 * особую звезду, и здесь то же.
 */
class MonsterSettlementTest {

    private final PlanetGenerator planets = new PlanetGenerator(new PopulationCalculator());
    private final GalaxyGenerator generator = new GalaxyGenerator(null, null, planets, new PopulationCalculator());

    private StarSystemEntity system() {
        StarSystemEntity system = new StarSystemEntity();
        system.setName("Chara");
        system.addPlanet(planets.planet("Chara", new PlanetGenerator.PlanetSpec(
                1, PlanetSize.MEDIUM, PlanetClimate.TERRAN, MineralRichness.AVERAGE)));
        return system;
    }

    @Test
    @DisplayName("Страж достаётся только особой звезде: жребий обычных систем его не берёт")
    void guardianIsOnlyForTheSpecialStar() {
        Random random = new Random(909101L);

        // Тысяча жребийных систем: при старом коде Страж выпал бы здесь десятки раз —
        // вес его был 1 из 15 монстров. Ни один не должен выпасть теперь.
        for (int i = 0; i < 1000; i++) {
            StarSystemEntity system = system();
            generator.settleMonster(system, false, random, 100);
            assertThat(system.getMonster())
                    .as("жребий обычной системы №%d", i)
                    .isNotEqualTo(SpaceMonster.GUARDIAN);
        }

        // Особая звезда — его дом, и там он стоит всегда.
        StarSystemEntity special = system();
        generator.settleMonster(special, true, random, 0);
        assertThat(special.getMonster()).isEqualTo(SpaceMonster.GUARDIAN);
        assertThat(special.getMonsterStrength()).isEqualTo(SpaceMonster.GUARDIAN.getStrength());
    }

    @Test
    @DisplayName("Бродяги жребия и налётов — все чудища, кроме Стража")
    void roamersSkipTheGuardian() {
        assertThat(SpaceMonster.roamers())
                .doesNotContain(SpaceMonster.GUARDIAN)
                .containsExactly(SpaceMonster.AMOEBA, SpaceMonster.CRYSTAL, SpaceMonster.EEL,
                        SpaceMonster.HYDRA, SpaceMonster.DRAGON);
    }
}
