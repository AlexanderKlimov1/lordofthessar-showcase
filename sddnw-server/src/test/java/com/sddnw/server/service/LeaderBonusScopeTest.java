package com.sddnw.server.service;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Прибавка колониального лидера достаётся только колониям его империи — п. 6 (журнал, пункт 33, 16.10.2026).
 * <p>
 * Прежде прибавки всех империй сливались по системе: духовный лидер соседа поднимал мораль чужим колониям, а при
 * двух лидерах в одной системе побеждал последний в обходе по UUID игрока, и партия переставала повторяться.
 */
class LeaderBonusScopeTest {

    @Test
    void leaderHelpsOnlyOwnColoniesOfHisSystem() {
        UUID mine = UUID.randomUUID();
        UUID theirs = UUID.randomUUID();
        StarSystemEntity system = new StarSystemEntity();
        system.setId(UUID.randomUUID());
        PlanetEntity own = colony(system, mine);
        PlanetEntity neighbour = colony(system, theirs);

        Map<UUID, Map<UUID, Map<String, Integer>>> bonuses = Map.of(
                mine, Map.of(system.getId(), Map.of(MoraleRules.SPIRITUAL_ABILITY, 5)),
                theirs, Map.of(system.getId(), Map.of(MoraleRules.SPIRITUAL_ABILITY, 10)));
        ColonyService.ColonyContext context = new ColonyService.ColonyContext(Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), bonuses, Map.of(mine, List.of(own), theirs, List.of(neighbour)));

        assertEquals(5, context.leaderPercent(own, MoraleRules.SPIRITUAL_ABILITY));
        assertEquals(10, context.leaderPercent(neighbour, MoraleRules.SPIRITUAL_ABILITY));
    }

    private static PlanetEntity colony(StarSystemEntity system, UUID owner) {
        PlanetEntity planet = new PlanetEntity();
        planet.setId(UUID.randomUUID());
        planet.setName("Alcyoneus " + owner.toString().substring(0, 4));
        planet.setOwnerPlayerId(owner);
        planet.setPopulation(4);
        planet.setStarSystem(system);
        return planet;
    }
}
