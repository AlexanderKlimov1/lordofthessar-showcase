package com.sddnw.server.service;

import com.sddnw.server.domain.entity.DiplomacyRelationEntity;
import com.sddnw.server.domain.entity.FleetEntity;
import com.sddnw.server.domain.entity.FleetShipEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.ShipDesignEntity;
import com.sddnw.server.domain.enums.DiplomacyStance;
import com.sddnw.server.domain.enums.ShipRole;
import com.sddnw.server.repository.DiplomacyRelationRepository;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.FleetShipRepository;
import com.sddnw.server.repository.ShipDesignRepository;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Блокада системы — п. 4.1.1, п. 15 (22.10.2026, перенос MOO II, решение хозяина проекта).
 * <p>
 * Правило оригинала: «even the puniest warship can blockade a system that has no warships defending it» — боевой
 * корабль империи, воюющей с хозяином колонии, стоит в системе, а своих боевых кораблей у хозяина там нет. Тогда
 * грузовики в систему и из неё не ходят (еду колониям системы не везут, и их излишек никуда не уходит), а еда и
 * производство колоний системы падают вдвое; наука не страдает. Снимается блокада, как только блокирующий ушёл,
 * погиб или в системе встал свой боевой флот.
 * <p>
 * Прежде блокады не было вовсе: объявленная война не значила ничего, пока враг не высаживал десант.
 */
@Service
public class BlockadeService {

    private final DiplomacyRelationRepository relationRepository;
    private final FleetRepository fleetRepository;
    private final FleetShipRepository fleetShipRepository;
    private final ShipDesignRepository shipDesignRepository;

    public BlockadeService(DiplomacyRelationRepository relationRepository,
                           FleetRepository fleetRepository,
                           FleetShipRepository fleetShipRepository,
                           ShipDesignRepository shipDesignRepository) {
        this.relationRepository = relationRepository;
        this.fleetRepository = fleetRepository;
        this.fleetShipRepository = fleetShipRepository;
        this.shipDesignRepository = shipDesignRepository;
    }

    /**
     * Блокированные системы хозяев этих колоний: хозяин → системы. В мирной галактике — одна выборка отношений и
     * пустой ответ: флоты читаются, только когда хоть кто-то из хозяев воюет.
     */
    public Map<UUID, Set<UUID>> blockades(Collection<PlanetEntity> colonies, Set<UUID> owners) {
        if (colonies.isEmpty() || owners.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Set<UUID>> enemies = new HashMap<>();
        for (DiplomacyRelationEntity relation : relationRepository.findAllByPlayerIdIn(owners)) {
            if (relation.getStance() == DiplomacyStance.WAR) {
                enemies.computeIfAbsent(relation.getPlayerId(), id -> new HashSet<>()).add(relation.getOtherPlayerId());
            }
        }
        if (enemies.isEmpty()) {
            return Map.of();
        }
        UUID gameId = colonies.iterator().next().getStarSystem().getGame().getId();
        Map<UUID, Set<UUID>> armed = armedBySystem(gameId);

        Map<UUID, Set<UUID>> blockaded = new HashMap<>();
        for (PlanetEntity colony : colonies) {
            UUID owner = colony.getOwnerPlayerId();
            Set<UUID> hostile = enemies.get(owner);
            if (owner == null || hostile == null) {
                continue;
            }
            UUID system = colony.getStarSystem().getId();
            Set<UUID> present = armed.getOrDefault(system, Set.of());
            if (!present.contains(owner) && present.stream().anyMatch(hostile::contains)) {
                blockaded.computeIfAbsent(owner, id -> new HashSet<>()).add(system);
            }
        }
        return blockaded;
    }

    /** Чьи боевые корабли стоят в каждой системе партии (не в пути). */
    private Map<UUID, Set<UUID>> armedBySystem(UUID gameId) {
        Map<UUID, FleetEntity> standing = fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getTargetSystemId() == null && fleet.getStarSystemId() != null)
                .filter(fleet -> fleet.getShips() > 0)
                .collect(Collectors.toMap(FleetEntity::getId, Function.identity()));
        if (standing.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ShipDesignEntity> designs = shipDesignRepository.findAllByGameId(gameId).stream()
                .collect(Collectors.toMap(ShipDesignEntity::getId, Function.identity()));
        Map<UUID, Set<UUID>> armed = new HashMap<>();
        for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdIn(standing.keySet())) {
            ShipDesignEntity design = designs.get(row.getDesignId());
            if (row.getShips() > 0 && design != null && design.getRole() == ShipRole.WARSHIP) {
                FleetEntity fleet = standing.get(row.getFleetId());
                armed.computeIfAbsent(fleet.getStarSystemId(), id -> new HashSet<>()).add(fleet.getOwnerPlayerId());
            }
        }
        return armed;
    }
}
