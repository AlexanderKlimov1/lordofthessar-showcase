package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.SpaceMonster;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Что стережёт чудище — п. 11.1: только систему ценнее средней. */
class LairRulesTest {

    @Test
    @DisplayName("Ценность планеты — жители, их выработка и находка")
    void planetValue() {
        assertEquals(10 * (5 + 2), LairRules.planetValue(planet(10, MineralRichness.RICH, null)));
        assertEquals(LairRules.FIND_VALUE, LairRules.planetValue(planet(0, MineralRichness.POOR, PlanetFind.GOLD_DEPOSITS)));
    }

    @Test
    @DisplayName("Чудище бедной системы уходит в богатую свободную, а без такой — снимается")
    void monstersMoveToRichSystems() {
        StarSystemEntity poor = system("Poor", 2, SpaceMonster.DRAGON);
        StarSystemEntity rich = system("Rich", 20, null);
        StarSystemEntity middle = system("Middle", 8, null);
        StarSystemEntity alsoPoor = system("AlsoPoor", 1, SpaceMonster.AMOEBA);

        LairRules.relocate(List.of(poor, rich, middle, alsoPoor), new Random(1));

        assertNull(poor.getMonster(), "бедную систему никто не сторожит");
        assertNull(alsoPoor.getMonster());
        // Средняя ценность (2 + 20 + 8 + 1) / 4 × 5 ≈ 39: «Middle» (40) и «Rich» (100) богаче её.
        assertEquals(java.util.Set.of(SpaceMonster.DRAGON, SpaceMonster.AMOEBA),
                java.util.Set.of(rich.getMonster(), middle.getMonster()), "чудища ушли к ценным мирам");
        assertEquals(rich.getMonster().getStrength(), rich.getMonsterStrength(), "сила переезжает вместе с чудищем");
    }

    @Test
    @DisplayName("Чудище, уже сидящее у ценного мира, остаётся на месте")
    void richLairStays() {
        StarSystemEntity rich = system("Rich", 20, SpaceMonster.HYDRA);
        StarSystemEntity poor = system("Poor", 2, null);
        LairRules.relocate(List.of(rich, poor), new Random(1));
        assertEquals(SpaceMonster.HYDRA, rich.getMonster());
        assertTrue(poor.getMonster() == null);
    }

    private static StarSystemEntity system(String name, int population, SpaceMonster monster) {
        StarSystemEntity system = new StarSystemEntity();
        system.setName(name);
        system.getPlanets().add(planet(population, MineralRichness.RICH, null));
        system.setMonster(monster);
        system.setMonsterStrength(monster == null ? null : monster.getStrength());
        return system;
    }

    private static PlanetEntity planet(int population, MineralRichness minerals, PlanetFind find) {
        PlanetEntity planet = new PlanetEntity();
        planet.setMaxPopulation(population);
        planet.setMinerals(minerals);
        planet.setFind(find);
        return planet;
    }
}
