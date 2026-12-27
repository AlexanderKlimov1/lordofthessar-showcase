package com.sddnw.server.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sddnw.server.config.GameProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Дизайн ИИ с учётом угроз — п. 8, п. 15 (22.10.2026): щит врага, его противоракеты и дальность
 * собственных ракет меняют вес ствола при выборе.
 */
class AiDesignThreatsTest {

    private final ShipCatalog catalog = new ShipCatalog(
            new GameProperties(8, 4, 1.5, "star-names.txt",
                    "../resources/Technologies/tech.json",
                    "../resources/Buildings/buildings.json",
                    "../resources/Races/race-traits.json",
                    "../resources/Ships/ship-components.json",
                    "../resources/Leaders/leaders.json"),
            new ObjectMapper());

    private static final ShipDesignService.Threats NONE = new ShipDesignService.Threats(0, false, false);

    @Test
    @DisplayName("Щит врага срезает класс с каждого выстрела: лёгкий луч против щита X ничего не стоит")
    void shieldsEatLightShots() {
        assertEquals(0, ShipDesignService.threatenedDamage(catalog.component("laser-cannon"),
                new ShipDesignService.Threats(10, false, false), 32));
        assertTrue(ShipDesignService.threatenedDamage(catalog.component("plasma-cannon"),
                new ShipDesignService.Threats(10, false, false), 32) > 0);
    }

    @Test
    @DisplayName("Ракета, не достающая дальше луча, весит меньше; противоракеты срезают её вдвое")
    void missileRangeAndDefence() {
        int nuclearDrive = catalog.component("nuclear-drive").amount(com.sddnw.server.domain.enums.ShipEffectType.COMBAT_SPEED);
        // Ядерный двигатель: ракета летит 10 клеток за круг, два круга — 20 из 24 клеток луча.
        assertEquals(20, BattleRules.missileRange(nuclearDrive));
        int shortRange = ShipDesignService.threatenedDamage(catalog.component("nuclear-missile"), NONE, nuclearDrive);
        int longRange = ShipDesignService.threatenedDamage(catalog.component("nuclear-missile"), NONE, 32);
        assertEquals(8 * 20 / 24, shortRange);
        assertEquals(8, longRange);
        assertEquals(4, ShipDesignService.threatenedDamage(catalog.component("nuclear-missile"),
                new ShipDesignService.Threats(0, true, false), 32));
    }
}
