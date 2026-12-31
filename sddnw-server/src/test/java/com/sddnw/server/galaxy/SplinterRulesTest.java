package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.GalaxySize;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.PlanetSize;
import com.sddnw.server.domain.enums.SpaceMonster;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Осколки колоний — правило хозяина 30.12.2026: счёт от размера галактики (1/2/3/4), каждый
 * осколок под охраной не слабее угря, как в оригинале: «No splinter worlds unless there is
 * a monster guarding it» (1.50 Manual, mapgen /nosplint).
 */
class SplinterRulesTest {

    @Test
    @DisplayName("Счёт осколков от размера: 1, 2, 3 и 4")
    void countFollowsGalaxySize() {
        assertThat(SplinterRules.count(GalaxySize.SMALL)).isEqualTo(1);
        assertThat(SplinterRules.count(GalaxySize.MEDIUM)).isEqualTo(2);
        assertThat(SplinterRules.count(GalaxySize.LARGE)).isEqualTo(3);
        assertThat(SplinterRules.count(GalaxySize.HUGE)).isEqualTo(4);
    }

    @Test
    @DisplayName("Осколок ложится на свободную годную планету, и охрана системы не слабее угря")
    void splintersGetStrongGuards() {
        StarSystemEntity clean = system("Clean");                       // без сторожа
        StarSystemEntity amoebaLair = system("Amoeba");                 // сторож слабей угря
        amoebaLair.setMonster(SpaceMonster.AMOEBA);
        amoebaLair.setMonsterStrength(SpaceMonster.AMOEBA.getStrength());

        SplinterRules.place(List.of(clean, amoebaLair), 2, new Random(7L));

        assertThat(findOf(clean)).isEqualTo(PlanetFind.SPLINTER_COLONY);
        assertThat(findOf(amoebaLair)).isEqualTo(PlanetFind.SPLINTER_COLONY);
        assertThat(clean.getMonster().getStrength())
                .as("орех без сторожа получает его")
                .isGreaterThanOrEqualTo(SpaceMonster.EEL.getStrength());
        assertThat(amoebaLair.getMonster().getStrength())
                .as("амёба слабей угря — охрану заменяет жребий не слабее угря")
                .isGreaterThanOrEqualTo(SpaceMonster.EEL.getStrength())
                .isNotEqualTo(SpaceMonster.AMOEBA);
        assertThat(amoebaLair.getMonsterStrength()).isEqualTo(amoebaLair.getMonster().getStrength());
    }

    @Test
    @DisplayName("Сильный сторож остаётся, чужая находка не затирается, негодных кандидатов меньше счёта")
    void guardsAndFindsAreRespected() {
        StarSystemEntity dragonLair = system("Dragon");
        dragonLair.setMonster(SpaceMonster.DRAGON);
        dragonLair.setMonsterStrength(SpaceMonster.DRAGON.getStrength());
        PlanetEntity gold = planet(PlanetFind.GOLD_DEPOSITS);          // находка уже стоит
        StarSystemEntity withGold = system("Gold");
        withGold.addPlanet(gold);
        StarSystemEntity gasOnly = system("GasOnly");                   // годной планеты нет
        gasOnly.getPlanets().clear();
        gasOnly.addPlanet(planet(PlanetSize.HUGE, PlanetClimate.GAS_GIANT, null));

        SplinterRules.place(List.of(dragonLair, withGold, gasOnly), 3, new Random(11L));

        assertThat(findOf(dragonLair)).isEqualTo(PlanetFind.SPLINTER_COLONY);
        assertThat(dragonLair.getMonster()).isEqualTo(SpaceMonster.DRAGON);
        assertThat(gold.getFind()).as("жила не затёрта осколком").isEqualTo(PlanetFind.GOLD_DEPOSITS);
        assertThat(findOf(withGold)).as("осколок лёг на соседнюю свободную планету")
                .isEqualTo(PlanetFind.SPLINTER_COLONY);
        // «GasOnly» годной планеты не имеет: осколков вышло меньше счёта — галактика теснее правила.
        assertThat(gasOnly.getPlanets().get(0).getFind()).isNull();
        assertThat(gasOnly.getMonster()).isNull();
    }

    private static PlanetFind findOf(StarSystemEntity system) {
        return system.getPlanets().stream()
                .map(PlanetEntity::getFind)
                .filter(find -> find == PlanetFind.SPLINTER_COLONY)
                .findFirst().orElse(null);
    }

    private static StarSystemEntity system(String name) {
        StarSystemEntity system = new StarSystemEntity();
        system.setName(name);
        system.addPlanet(planet(null));
        return system;
    }

    private static PlanetEntity planet(PlanetFind find) {
        return planet(PlanetSize.MEDIUM, PlanetClimate.TERRAN, find);
    }

    private static PlanetEntity planet(PlanetSize size, PlanetClimate climate, PlanetFind find) {
        PlanetEntity planet = new PlanetEntity();
        planet.setPlanetSize(size);
        planet.setClimate(climate);
        planet.setMaxPopulation(PlanetClimate.TERRAN.equals(climate) ? 8 : 0);
        planet.setMinerals(MineralRichness.AVERAGE);
        planet.setFind(find);
        return planet;
    }
}
