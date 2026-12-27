package com.sddnw.server.service;

import com.sddnw.server.domain.enums.AiPersonality;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Биологические бомбы (пункт 25) и доктрины модулей ИИ — 14.10.2026. */
class BioBombAndDoctrineTest {

    @Test
    @DisplayName("Споры смерти убивают одного жителя, биотерминатор двоих; медицина жертвы режет их шансом")
    void bioBombsKillWholeColonists() {
        Random random = new Random(7);
        assertThat(BombardmentRules.bioKills(100, random)).isEqualTo(1);
        assertThat(BombardmentRules.bioKills(200, random)).isEqualTo(2);
        int halved = 0;
        for (int i = 0; i < 1000; i++) {
            halved += BombardmentRules.bioKills(BombardmentRules.bioChancePercent(100, List.of(
                    PopulationCalculator.MICROBIOTICS)), random);
        }
        assertThat(halved).isBetween(430, 570);
    }

    @Test
    @DisplayName("Биотерминатор на бомбу убивает больше нейтрониевой, споры смерти — меньше")
    void bioTerminatorBeatsNeutronium() {
        assertThat(BombardmentRules.colonistsPerBombCentis(1, 200))
                .isGreaterThan(BombardmentRules.colonistsPerBombCentis(60, 0));
        assertThat(BombardmentRules.colonistsPerBombCentis(1, 100))
                .isLessThan(BombardmentRules.colonistsPerBombCentis(60, 0));
    }

    @Test
    @DisplayName("Доктрина ставит свои модули сразу за боевыми отсеками, без повторов; без характера — общий порядок")
    void doctrineGoesFirst() {
        List<String> ghost = ShipDesignService.specialOrder(AiPersonality.ERRATIC);
        assertThat(ghost.get(0)).isEqualTo("battle-pods");
        assertThat(ghost.get(1)).isEqualTo("phasing-cloak");
        assertThat(ghost).doesNotHaveDuplicates();
        assertThat(ShipDesignService.specialOrder(AiPersonality.XENOPHOBIC).get(1)).isEqualTo("hard-shields");
        assertThat(ShipDesignService.specialOrder(null)).isEqualTo(ShipDesignService.specialOrder(null));
        assertThat(ShipDesignService.specialOrder(null).get(0)).isEqualTo("battle-pods");
    }
}
