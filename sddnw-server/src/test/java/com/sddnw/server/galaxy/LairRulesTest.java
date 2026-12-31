package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.PlanetSize;
import com.sddnw.server.service.PopulationCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Что стерегёт чудище — правило хозяина проекта 30.12.2026 (баг той же партии: угорь стерёг
 * большую земную бедную планету): охраняемое — планета не меньше «большой, от болота до
 * Гайи, богатой, с золотой либо самоцветной жилой», а туземцы годятся сами по себе. Нет
 * такой — лучшая пригодная планета поднимается до планки; привести негде — сторожа не будет.
 */
class LairRulesTest {

    private final PopulationCalculator population = new PopulationCalculator();

    @Test
    @DisplayName("Большая богатая планета с жилой проходит минимум охраняемого")
    void richGuardedPlanetPasses() {
        assertThat(LairRules.guarded(planet(PlanetSize.LARGE, PlanetClimate.TERRAN,
                MineralRichness.RICH, PlanetFind.GOLD_DEPOSITS))).isTrue();
        assertThat(LairRules.guarded(planet(PlanetSize.HUGE, PlanetClimate.GAIA,
                MineralRichness.ULTRA_RICH, PlanetFind.GEM_DEPOSITS))).isTrue();
        assertThat(LairRules.guarded(planet(PlanetSize.MEDIUM, PlanetClimate.SWAMP,
                MineralRichness.RICH, PlanetFind.NATIVES))).isTrue();
    }

    @Test
    @DisplayName("Бедные, мелкие, без жилы и без туземцев — не охраняются")
    void poorPlanetIsNotGuarded() {
        // Тот самый угорь: большая земная, но бедная и без жилы — сторожить нечего.
        assertThat(LairRules.guarded(planet(PlanetSize.LARGE, PlanetClimate.TERRAN,
                MineralRichness.POOR, null))).isFalse();
        assertThat(LairRules.guarded(planet(PlanetSize.LARGE, PlanetClimate.TERRAN,
                MineralRichness.RICH, null))).isFalse();
        assertThat(LairRules.guarded(planet(PlanetSize.MEDIUM, PlanetClimate.TERRAN,
                MineralRichness.RICH, PlanetFind.GOLD_DEPOSITS))).isFalse();
        assertThat(LairRules.guarded(planet(PlanetSize.LARGE, PlanetClimate.TUNDRA,
                MineralRichness.RICH, PlanetFind.GOLD_DEPOSITS))).isFalse();
    }

    @Test
    @DisplayName("Недостойная система при возможности приводится к планке: размер, климат, недра, жила")
    void systemIsUpgradedToTheStandard() {
        PlanetEntity poor = planet(PlanetSize.MEDIUM, PlanetClimate.TUNDRA, MineralRichness.POOR, null);
        StarSystemEntity system = system(poor);

        assertThat(LairRules.ensureGuarded(system, population)).isTrue();

        assertThat(poor.getPlanetSize()).isEqualTo(PlanetSize.LARGE);
        assertThat(poor.getClimate()).isEqualTo(PlanetClimate.TERRAN);
        assertThat(poor.getMinerals()).isEqualTo(MineralRichness.RICH);
        assertThat(poor.getFind()).isEqualTo(PlanetFind.GOLD_DEPOSITS);
        assertThat(poor.getMaxPopulation())
                .isEqualTo(population.maxPopulation(PlanetSize.LARGE, PlanetClimate.TERRAN));
    }

    @Test
    @DisplayName("Уже проходящая планета не перекрашивается, туземцы не трогаются вовсе")
    void guardedPlanetIsLeftAlone() {
        PlanetEntity natives = planet(PlanetSize.MEDIUM, PlanetClimate.TUNDRA, MineralRichness.POOR,
                PlanetFind.NATIVES);
        assertThat(LairRules.ensureGuarded(system(natives), population)).isTrue();
        assertThat(natives.getClimate()).isEqualTo(PlanetClimate.TUNDRA);
        assertThat(natives.getPlanetSize()).isEqualTo(PlanetSize.MEDIUM);

        PlanetEntity rich = planet(PlanetSize.LARGE, PlanetClimate.ARID, MineralRichness.ULTRA_RICH,
                PlanetFind.GEM_DEPOSITS);
        assertThat(LairRules.ensureGuarded(system(rich), population)).isTrue();
        assertThat(rich.getClimate()).isEqualTo(PlanetClimate.ARID);
        assertThat(rich.getMinerals()).isEqualTo(MineralRichness.ULTRA_RICH);
    }

    @Test
    @DisplayName("Приводить негде — одни газовые гиганты не становятся логовом")
    void uninhabitableSystemGetsNoLair() {
        PlanetEntity gasGiant = planet(PlanetSize.HUGE, PlanetClimate.GAS_GIANT, MineralRichness.RICH, null);
        assertThat(LairRules.ensureGuarded(system(gasGiant), population)).isFalse();
    }

    @Test
    @DisplayName("У красной звезды логово не заводится: «богатых недр нет вовсе» — примета цвета")
    void redStarGetsNoManufacturedLair() {
        // Правило п. 132: у красной звезды богатых недр не бывает вовсе, и сторож не должен
        // их заводить — иначе первая же охраняемая система сломала бы примету цвета (30.12.2026,
        // поймал регресс: четыре «богатых» у красных подняли наши логовища).
        PlanetEntity poor = planet(PlanetSize.MEDIUM, PlanetClimate.TUNDRA, MineralRichness.POOR, null);
        StarSystemEntity red = system(poor);
        red.setStarColor(com.sddnw.server.domain.enums.StarColor.RED);
        assertThat(LairRules.ensureGuarded(red, population)).isFalse();
        assertThat(poor.getMinerals()).isEqualTo(MineralRichness.POOR);

        // Туземцы у красной бывают — находка цвету не подчиняется, их охраняют как есть.
        PlanetEntity natives = planet(PlanetSize.MEDIUM, PlanetClimate.TUNDRA, MineralRichness.POOR,
                PlanetFind.NATIVES);
        StarSystemEntity redWithNatives = system(natives);
        redWithNatives.setStarColor(com.sddnw.server.domain.enums.StarColor.RED);
        assertThat(LairRules.ensureGuarded(redWithNatives, population)).isTrue();
    }

    private static StarSystemEntity system(PlanetEntity planet) {
        StarSystemEntity system = new StarSystemEntity();
        system.setName("Rotanev");
        system.addPlanet(planet);
        return system;
    }

    private static PlanetEntity planet(PlanetSize size, PlanetClimate climate, MineralRichness minerals,
                                       PlanetFind find) {
        PlanetEntity planet = new PlanetEntity();
        planet.setPlanetSize(size);
        planet.setClimate(climate);
        planet.setMinerals(minerals);
        planet.setFind(find);
        return planet;
    }
}
