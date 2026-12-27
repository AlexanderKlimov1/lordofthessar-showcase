package com.sddnw.server.service;

import com.sddnw.server.domain.RaceEffects;
import com.sddnw.server.domain.ShipHull;
import com.sddnw.server.domain.ShipStats;
import com.sddnw.server.domain.entity.FleetEntity;
import com.sddnw.server.domain.entity.FleetShipEntity;
import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerTechnologyEntity;
import com.sddnw.server.domain.entity.ShipDesignEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.PlayerType;
import com.sddnw.server.domain.enums.ShipRole;
import com.sddnw.server.domain.enums.SpaceMonster;
import com.sddnw.server.domain.enums.ShipComponentSlot;
import com.sddnw.server.domain.enums.ShipEffectType;
import com.sddnw.server.dto.FleetGroupDto;
import com.sddnw.server.dto.FleetShipDto;
import com.sddnw.server.dto.FleetShipOrder;
import com.sddnw.server.dto.FleetWeaponDto;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.FleetShipRepository;
import com.sddnw.server.repository.PlayerTechnologyRepository;
import com.sddnw.server.repository.StarSystemRepository;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Флоты империй — п. 8.
 * <p>
 * Корабль строит колония выбранным проектом (п. 8), а встаёт он в флот своей системы: флот
 * у игрока один на систему. Флот знает, из чего собран: {@link FleetShipEntity} держит
 * корабли по проектам, а общее их число остаётся в самом флоте — по нему считают бой,
 * разведка и слепок партии. Обе величины меняются здесь и только вместе.
 * <p>
 * <b>Сила флота</b> — сумма боевых сил его кораблей, а сила корабля приходит из его
 * проекта ({@code ShipDesignRules.power}). Поэтому десять фрегатов больше не равны десяти
 * дредноутам, как было, пока корабль был безымянным.
 * <p>
 * <b>Инициатива</b> решает, кто при встрече выбирает первым: атаковать или разойтись.
 * Сила флота, помноженная на скорость его кораблей: быстрый успевает навязать бой,
 * сильный — его выдержать. Реконструкция: в MOO II очередь хода задаёт тактическая сцена,
 * которой в игре ещё нет. Формула правится здесь, остальному коду видно только число.
 * <p>
 * <b>Перелёт мгновенный</b> — времени в пути нет. Это упрощение: расстояния и скорости
 * встанут сюда же, а встречи флотов и бой от этого не изменятся.
 * <p>
 * <b>Разведка — дело флота</b> (п. 15). Лететь можно к любой звезде: светило видно из
 * любой точки галактики, а вот что в системе — неизвестно, пока туда не пришёл корабль.
 * Приход флота и открывает систему: её название, планеты и хозяев, а заодно знакомит с
 * этими хозяевами. Сканеры сюда не вмешиваются — они показывают присутствие, но не состав.
 */
@Service
public class FleetService {

    private static final Logger log = LoggerFactory.getLogger(FleetService.class);

    private final FleetRepository fleetRepository;

    /** Действующие галактические события — шторм задерживает вылет (п. 11.1, 22.10.2026). */
    private GalacticEffects galacticEffects;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setGalacticEffects(GalacticEffects galacticEffects) {
        this.galacticEffects = galacticEffects;
    }

    private int fluxDelay(com.sddnw.server.domain.entity.GameEntity game) {
        return galacticEffects == null ? 0 : galacticEffects.fluxDelay(game.getId(), game.getTurn());
    }
    private final EmpireActivityService activity;
    private final FleetShipRepository fleetShipRepository;
    private final StarSystemRepository starSystemRepository;
    private final RaceService raceService;
    private final ExplorationService explorationService;
    private final PlayerEventService playerEvents;
    private final ShipDesignService shipDesignService;
    /**
     * Договоры — п. 15: минное поле своих и союзников не трогает.
     * <p>
     * Зависимость односторонняя: дипломатия о флотах ничего не знает, и кольца не выходит.
     */
    private final DiplomacyService diplomacyService;
    private final ShipDesignRules shipDesignRules;
    private final ShipCatalog shipCatalog;
    private final PlayerTechnologyRepository playerTechnologyRepository;
    private final FlightRules flightRules;
    /** Награда за разведку системы с находкой — п. 4.1: артефакты платят нашедшему. */
    private final PlanetFindReward findReward;
    private final LeaderBonusService leaderBonuses;
    /** Кто из людей ушёл из-за стола — его империю ведёт ИИ (backlog-promo, пункт 11). */
    private final PresenceService presence;
    private final Messages messages;
    private final IntelService intelService;
    /** Постройки колоний — чужой варп-перехватчик в системе цели (п. 8). */
    private final com.sddnw.server.repository.PlanetBuildingRepository planetBuildingRepository;
    private final BuildingCatalog buildingCatalog;

    public FleetService(FleetRepository fleetRepository,
                        FleetShipRepository fleetShipRepository,
                        StarSystemRepository starSystemRepository,
                        RaceService raceService,
                        ExplorationService explorationService,
                        PlayerEventService playerEvents,
                        ShipDesignService shipDesignService,
                        ShipDesignRules shipDesignRules,
                        ShipCatalog shipCatalog,
                        PlayerTechnologyRepository playerTechnologyRepository,
                        FlightRules flightRules,
                        LeaderBonusService leaderBonuses,
                        EmpireActivityService activity,
                        DiplomacyService diplomacyService,
                        PlanetFindReward findReward,
                        PresenceService presence,
                        Messages messages,
                        IntelService intelService,
                        com.sddnw.server.repository.PlanetBuildingRepository planetBuildingRepository,
                        BuildingCatalog buildingCatalog) {
        this.planetBuildingRepository = planetBuildingRepository;
        this.buildingCatalog = buildingCatalog;
        this.intelService = intelService;
        this.presence = presence;
        this.messages = messages;
        this.diplomacyService = diplomacyService;
        this.findReward = findReward;
        this.leaderBonuses = leaderBonuses;
        this.activity = activity;
        this.fleetRepository = fleetRepository;
        this.fleetShipRepository = fleetShipRepository;
        this.starSystemRepository = starSystemRepository;
        this.raceService = raceService;
        this.explorationService = explorationService;
        this.playerEvents = playerEvents;
        this.shipDesignService = shipDesignService;
        this.shipDesignRules = shipDesignRules;
        this.shipCatalog = shipCatalog;
        this.playerTechnologyRepository = playerTechnologyRepository;
        this.flightRules = flightRules;
    }

    /**
     * Флоты игрока — п. 8: и стоящие в системах, и те, что сейчас в пути.
     * <p>
     * Летящие приходят вместе со стоящими: игрок должен видеть на карте, куда ушли его
     * корабли, — иначе отданный приказ исчезал бы до самого прибытия.
     */
    @Transactional(readOnly = true)
    public List<FleetGroupDto> fleetsOf(PlayerEntity player) {
        List<FleetEntity> fleets = fleetRepository.findAllByOwnerPlayerId(player.getId()).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .toList();
        if (fleets.isEmpty()) {
            return List.of();
        }

        Map<UUID, String> names = systemNames(player.getGame().getId());
        Combat combat = combat(player);
        Map<UUID, List<FleetShipEntity>> composition = composition(fleets);
        // Топливо империи спрашивается ОДИН раз на все её флоты: у каждого к нему
        // прибавляются только проценты его собственных баков — п. 8.
        Set<String> technologies = technologies(player);
        Reach reach = new Reach(player.getGame().getId(), player.getId(), technologies);

        return fleets.stream()
                .map(fleet -> toDto(fleet, composition.getOrDefault(fleet.getId(), List.of()), combat,
                        names, technologies, reach))
                .sorted(Comparator.comparing(FleetGroupDto::systemName))
                .toList();
    }

    /** Флот для клиента: состав, боевые числа и маршрут, если флот в пути. */
    private FleetGroupDto toDto(FleetEntity fleet, List<FleetShipEntity> rows, Combat combat,
                                Map<UUID, String> names, Set<String> technologies) {
        return toDto(fleet, rows, combat, names, technologies,
                new Reach(fleet.getGameId(), fleet.getOwnerPlayerId(), technologies));
    }

    private FleetGroupDto toDto(FleetEntity fleet, List<FleetShipEntity> rows, Combat combat,
                                Map<UUID, String> names, Set<String> technologies, Reach reach) {
        Integer power = combat.power(rows, fleet.getShips());
        return new FleetGroupDto(
                fleet.getId(),
                fleet.getStarSystemId(),
                names.getOrDefault(fleet.getStarSystemId(), "неизвестная система"),
                fleet.getShips(),
                initiative(power, combat.speed(rows)),
                power,
                combat.speed(rows),
                flightRules.rangeParsecs(technologies, combat.rangePercent(rows)),
                ships(rows, combat),
                fleet.getTargetSystemId(),
                fleet.getTargetSystemId() == null ? null : names.get(fleet.getTargetSystemId()),
                fleet.getDepartureTurn(),
                fleet.getArrivalTurn(),
                fleet.getAutoExplore(),
                fleet.getName(),
                fleet.getBattlesWon(),
                fleet.getBattlesLost(),
                Boolean.TRUE.equals(fleet.isInFlight()) ? reach.orderable(fleet) : null,
                Boolean.TRUE.equals(fleet.isInFlight()) ? reach.cancelable(fleet) : null);
    }

    /**
     * Досягаемость приказа для флотов одного игрока — п. 8 ({@link FlightRules#canOrder}). Базы,
     * системы и ход читаются лениво и один раз: с гиперпространственной связью или без флотов в пути
     * выборок нет вовсе. Только для запросов игрока, не изнутри хода.
     */
    private final class Reach {
        private final UUID gameId;
        private final UUID playerId;
        private final Set<String> technologies;
        private List<StarSystemEntity> bases;
        private List<StarSystemEntity> homes;
        private Map<UUID, StarSystemEntity> systems;
        private Integer turn;

        Reach(UUID gameId, UUID playerId, Set<String> technologies) {
            this.gameId = gameId;
            this.playerId = playerId;
            this.technologies = technologies;
        }

        Boolean orderable(FleetEntity fleet) {
            if (Boolean.TRUE.equals(flightRules.canRedirect(technologies))) {
                return Boolean.TRUE;
            }
            load();
            /*
              Отправленный на этом ходу ещё не улетел (21.10.2026): курс ему меняют свободно, без правил
              связи — приказ ещё не исполнялся (23.10.2026, решение хозяина проекта; прежде, с 22.10.2026,
              для этого требовалась своя база у звезды вылета).
             */
            if (fleet.getDepartureTurn() != null && fleet.getDepartureTurn() >= turn) {
                return Boolean.TRUE;
            }
            StarSystemEntity from = systems.get(fleet.getOriginSystemId());
            StarSystemEntity to = systems.get(fleet.getTargetSystemId());
            if (from == null || to == null) {
                return Boolean.FALSE;
            }
            double[] at = FlightRules.point(from.getXParsec(), from.getYParsec(), to.getXParsec(), to.getYParsec(),
                    fleet.getDepartureTurn(), fleet.getArrivalTurn(), turn);
            /*
              ДОМ СЛЫШИТ СВОИХ (23.10.2026, решение хозяина проекта): флот в пути, пока он в пределах дальности
              базовых баков (лучший изученный топливный элемент, без дополнительных баков) от своего родного
              мира, принимает приказ и без технологий связи. Отступление от MOO II, где без связи приказ
              слышат только у базы.
             */
            int homeReach = com.sddnw.server.domain.enums.FuelTech.baseRangeParsecs(technologies);
            if (homes.stream().anyMatch(home -> Math.hypot(home.getXParsec() - at[0], home.getYParsec() - at[1])
                    <= homeReach)) {
                return Boolean.TRUE;
            }
            if (bases.isEmpty()) {
                return Boolean.FALSE;
            }
            double nearest = bases.stream()
                    .mapToDouble(base -> Math.hypot(base.getXParsec() - at[0], base.getYParsec() - at[1]))
                    .min()
                    .orElse(Double.MAX_VALUE);
            return flightRules.canOrder(technologies, nearest);
        }

        /** Полёт отдан на этом ходу — его ещё можно отменить, где бы ни была база (22.10.2026). */
        Boolean cancelable(FleetEntity fleet) {
            load();
            return fleet.getDepartureTurn() != null && fleet.getDepartureTurn() >= turn;
        }

        private void load() {
            if (systems != null) {
                return;
            }
            List<StarSystemEntity> all = starSystemRepository.findAllByGameIdWithPlanets(gameId);
            systems = all.stream().collect(Collectors.toMap(StarSystemEntity::getId, system -> system));
            Map<UUID, StarSystemEntity> byPlanet = new java.util.HashMap<>();
            List<StarSystemEntity> ownHomes = new ArrayList<>();
            for (StarSystemEntity system : all) {
                for (com.sddnw.server.domain.entity.PlanetEntity planet : system.getPlanets()) {
                    if (playerId.equals(planet.getOwnerPlayerId())) {
                        byPlanet.put(planet.getId(), system);
                        if (Boolean.TRUE.equals(planet.getHomeworld())) {
                            ownHomes.add(system);
                        }
                    }
                }
            }
            homes = ownHomes;
            bases = byPlanet.isEmpty() ? List.of() : planetBuildingRepository.findAllByPlanetIdIn(byPlanet.keySet()).stream()
                    .filter(building -> Boolean.TRUE.equals(OrbitalDefenceRules.orbital(building.getBuildingCode())))
                    .map(building -> byPlanet.get(building.getPlanetId()))
                    .distinct()
                    .toList();
            turn = gameRepository.findById(gameId).orElseThrow().getTurn();
        }
    }

    /** Ход партии — для точки флота в пути (п. 8); выборка на запрос игрока. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.sddnw.server.repository.GameRepository gameRepository;

    /** Самое длинное имя флота: строка на значке и в окне флота, а не заголовок статьи. */
    public static final int FLEET_NAME_MAX = 48;

    /**
     * Дать флоту имя — field-backlog, пункт 141. Пустое имя снимает его. Хранимый текст игрока:
     * словарь его не трогает, и показывается он как есть.
     */
    @org.springframework.transaction.annotation.Transactional
    public void rename(PlayerEntity player, UUID fleetId, String name) {
        FleetEntity fleet = fleetRepository.findById(fleetId)
                .filter(found -> found.getOwnerPlayerId().equals(player.getId()))
                .orElseThrow(() -> new NotFoundException("fleet.notFound", fleetId));
        String clean = name == null ? "" : name.strip();
        if (clean.length() > FLEET_NAME_MAX) {
            throw new com.sddnw.server.web.error.BadRequestException("fleet.nameTooLong", String.valueOf(FLEET_NAME_MAX));
        }
        fleet.setName(clean.isEmpty() ? null : clean);
        fleetRepository.save(fleet);
    }

    /**
     * Характеристики проектов одного игрока — всё, что нужно, чтобы посчитать силу его
     * флотов. Берётся один раз на игрока: состав флотов читается пачкой, по флоту за
     * выборку не ходим.
     */
    private Combat combat(PlayerEntity player) {
        // Составы вычитываются ОДИН раз и отдаются обоим, кому они нужны: прежде
        // statsOf ходил за ними сам, а следом за ними же шёл itemsOf — два одинаковых
        // запроса на каждую сборку боевого контекста, а собирается он у всякого флота.
        Map<UUID, ShipDesignEntity> designs = shipDesignService.allDesignsOf(player);
        Map<UUID, java.util.List<ShipDesignRules.Item>> items =
                shipDesignService.itemsOf(designs.values());
        RaceEffects race = raceService.effects(player);
        return new Combat(shipDesignService.statsFromItems(designs.values(), items, race),
                designs, items, shipCatalog, shipDesignRules, race);
    }

    /**
     * Проекты игрока с их характеристиками: по ним считаются сила и скорость флота.
     * Проект корабля мог быть вытеснен новым — корабли по нему всё равно летают, поэтому
     * здесь и действующие, и вытесненные.
     */
    private record Combat(Map<UUID, ShipStats> stats,
                          Map<UUID, ShipDesignEntity> designs,
                          Map<UUID, List<ShipDesignRules.Item>> items,
                          ShipCatalog catalog,
                          ShipDesignRules rules,
                          RaceEffects race) {

        /**
         * Сила флота: сумма боевых сил его кораблей.
         * <p>
         * Состава может не быть вовсе — партия загружена из слепка, снятого до появления
         * проектов. Тогда корабль весит единицу, как весил безымянный корабль раньше:
         * флот без известного состава всё равно должен что-то значить в бою.
         */
        Integer power(List<FleetShipEntity> rows, Integer ships) {
            if (rows.isEmpty()) {
                return ships;
            }
            int total = 0;
            for (FleetShipEntity row : rows) {
                // Гражданский корабль силы флоту не добавляет: в MOO II он в бой не выходит
                // вовсе — п. 8. Флот из одних колониальных кораблей стоит ноль, и сосед,
                // сравнивая силы, видит именно это.
                if (!Boolean.TRUE.equals(combatShip(row.getDesignId()))) {
                    continue;
                }
                // Звание экипажа (п. 8, CrewRules) прибавляет меткости и защиты — в силе это процент.
                total += shipPower(row.getDesignId()) * row.getShips()
                        * (100 + CrewRules.bonus(row.getExperience())) / 100;
            }
            return total;
        }

        /**
         * Боевой ли это корабль. Проекта может не быть у партии из старого слепка — тогда
         * корабль считается боевым: гражданских в ней и не было.
         */
        Boolean combatShip(UUID designId) {
            ShipDesignEntity design = designs.get(designId);
            return design == null || Boolean.TRUE.equals(design.getRole().isCombat());
        }

        /**
         * Скорость флота — по самому медленному кораблю: строй идёт со скоростью
         * отстающего, как и положено флоту.
         * <p>
         * Надпространственная раса (п. 7) прибавляет свои парсеки уже к скорости строя,
         * а не к каждому кораблю: сама она складывает пространство, и складывает его
         * для всего флота разом.
         */
        Integer speed(List<FleetShipEntity> rows) {
            int speed = Integer.MAX_VALUE;
            for (FleetShipEntity row : rows) {
                ShipStats value = stats.get(row.getDesignId());
                if (value != null) {
                    speed = Math.min(speed, value.speed());
                }
            }
            int slowest = speed == Integer.MAX_VALUE ? 1 : speed;
            return Math.max(1, slowest + race.shipSpeedParsecs());
        }

        /**
         * Прибавка баков к дальности этого строя, в процентах, — п. 8.
         * <p>
         * Берётся по САМОМУ КОРОТКОМУ кораблю: флот идёт вместе, и корабль без баков
         * держит при себе весь строй — то же правило, что у скорости по самому
         * медленному. Проекта может не оказаться у партии из старого слепка: тогда баков
         * у корабля нет, и это верно — до 29.09.2026 их не было ни у кого.
         */
        Integer rangePercent(List<FleetShipEntity> rows) {
            int percent = Integer.MAX_VALUE;
            for (FleetShipEntity row : rows) {
                ShipStats value = stats.get(row.getDesignId());
                percent = Math.min(percent, value == null ? 0 : value.rangePercent());
            }
            return percent == Integer.MAX_VALUE ? 0 : percent;
        }

        /**
         * Сила одного корабля проекта. Проекта может не оказаться у партии, начатой до
         * появления подсистемы: тогда корабль весит единицу — столько же, сколько весил
         * безымянный корабль раньше.
         */
        Integer shipPower(UUID designId) {
            ShipStats value = stats.get(designId);
            return value == null ? 1 : rules.power(value);
        }

        /** Имя проекта; {@code null} — проекта среди проектов хозяина нет (см. {@link #strays}). */
        String designName(UUID designId) {
            ShipDesignEntity design = designs.get(designId);
            return design == null ? null : design.getName();
        }

        Boolean obsolete(UUID designId) {
            ShipDesignEntity design = designs.get(designId);
            return design != null && Boolean.TRUE.equals(design.getObsolete());
        }

        /**
         * Корпус проекта; {@code null} — проекта нет вовсе. Так бывает у партии, начатой
         * до появления проектов кораблей: корабль в строю есть, а чертежа под ним нет.
         */
        ShipHull hull(UUID designId) {
            ShipDesignEntity design = designs.get(designId);
            return design == null ? null : catalog.hull(design.getHullCode());
        }

        /** Компоненты проекта в порядке справочника; пусто — проект неизвестен. */
        List<ShipDesignRules.Item> componentsOf(UUID designId) {
            return items.getOrDefault(designId, List.of());
        }

        /**
         * Щит корабля — карточка экрана флота пишет его название, а не число: в MOO II
         * там стоит «Class III Shield» либо «No Shield». Число щита и без того входит
         * в общую живучесть корабля.
         */
        String shield(UUID designId) {
            return componentsOf(designId).stream()
                    .filter(item -> item.component().slot() == ShipComponentSlot.SHIELD)
                    .map(item -> item.component().name())
                    .findFirst()
                    .orElse(null);
        }

        /**
         * Вооружение корабля строками «сколько — чем — на какой урон» (п. 8).
         * <p>
         * Урон строки считается тем же произведением, что копится в залп проекта: урон
         * ствола на число выстрелов и на число стволов. Приборы и раса сюда не входят —
         * они уже учтены в залпе всего корабля, и в строке дали бы двойной счёт.
         */
        List<FleetWeaponDto> weapons(UUID designId) {
            return componentsOf(designId).stream()
                    .filter(item -> item.component().slot() == ShipComponentSlot.WEAPON)
                    .map(item -> new FleetWeaponDto(
                            item.component().name(),
                            item.count(),
                            item.component().amount(ShipEffectType.WEAPON_DAMAGE)
                                    * item.component().amount(ShipEffectType.WEAPON_SHOTS)
                                    * item.count()))
                    .toList();
        }

        /** Особые модули корабля: боевые отсеки, усиленный корпус, десант. */
        List<String> specials(UUID designId) {
            return componentsOf(designId).stream()
                    .filter(item -> item.component().slot() == ShipComponentSlot.SPECIAL)
                    .map(item -> item.count() > 1
                            ? item.component().name() + " × " + item.count()
                            : item.component().name())
                    .toList();
        }
    }

    /**
     * Проекты кораблей флота, которых нет среди проектов его хозяина (05.11.2026, ошибка с хостинга): такой
     * корабль в окне флота подписывался UUID проекта, а разведку ему сервер не давал, хотя окно кнопку показывало.
     * Проект ищется по всей базе; не нашёлся вовсе — корабль боевой и подписан словами «проект утерян»
     * (у партий, начатых до проектов кораблей, чертежа под кораблём нет совсем, см. {@link Combat#hull}).
     */
    private Map<UUID, ShipDesignEntity> strays(List<FleetShipEntity> rows, Combat combat) {
        return shipDesignService.byIds(rows.stream().map(FleetShipEntity::getDesignId)
                .filter(id -> !combat.designs().containsKey(id)).collect(Collectors.toCollection(java.util.LinkedHashSet::new)));
    }

    /** Состав флота для экрана: какие корабли и сколько их. */
    private List<FleetShipDto> ships(List<FleetShipEntity> rows, Combat combat) {
        List<FleetShipDto> ships = new ArrayList<>(rows.size());
        Map<UUID, ShipDesignEntity> strays = strays(rows, combat);
        for (FleetShipEntity row : rows) {
            ShipStats stats = combat.stats().get(row.getDesignId());
            ShipDesignEntity design = combat.designs().getOrDefault(row.getDesignId(), strays.get(row.getDesignId()));
            ShipHull hull = design == null ? null : shipCatalog.hull(design.getHullCode());
            ships.add(new FleetShipDto(
                    row.getDesignId(),
                    design == null ? messages.get("fleet.unknownDesign") : messages.shown(design.getName()),
                    design == null ? null : design.getHullCode(),
                    hull == null ? null : hull.name(),
                    hull == null ? null : hull.sortOrder(),
                    row.getShips(),
                    stats == null ? 0 : stats.attack(),
                    stats == null ? 0 : stats.defense(),
                    combat.shield(row.getDesignId()),
                    combat.weapons(row.getDesignId()),
                    combat.specials(row.getDesignId()),
                    combat.obsolete(row.getDesignId()),
                    design == null ? ShipRole.WARSHIP.name() : design.getRole().name(),
                    row.getColonists(),
                    stats == null ? 0 : stats.rangePercent(),
                    CrewRules.level(row.getExperience()),
                    CrewRules.bonus(row.getExperience())));
        }
        return ships;
    }

    /** Состав нескольких флотов — одной выборкой. */
    public Map<UUID, List<FleetShipEntity>> composition(List<FleetEntity> fleets) {
        List<UUID> ids = fleets.stream().map(FleetEntity::getId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<FleetShipEntity>> composition = new HashMap<>(ids.size());
        for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdIn(ids)) {
            composition.computeIfAbsent(row.getFleetId(), key -> new ArrayList<>()).add(row);
        }
        return composition;
    }

    /**
     * Ставит построенный корабль в строй — вызывается фазой производства (п. 10).
     * Флот заводится сам, если в этой системе его ещё не было.
     * <p>
     * Корабль встаёт в строй со своим проектом: строка состава либо находится, либо
     * заводится. Общее число кораблей флота растёт вместе с ней — эти две величины
     * расходиться не должны.
     */
    @Transactional
    public FleetEntity addShip(UUID gameId, UUID ownerPlayerId, UUID starSystemId, Integer turn,
                               UUID designId) {
        return addShip(gameId, ownerPlayerId, starSystemId, turn, designId, 0);
    }

    /**
     * Тот же новый корабль, но с грузом жителей — п. 4.1, п. 12: поселенцы колониального
     * корабля и десант транспорта. Груз копится на строке состава: два транспорта в одной
     * строке везут вдвое больше бойцов.
     */
    @Transactional
    public FleetEntity addShip(UUID gameId, UUID ownerPlayerId, UUID starSystemId, Integer turn,
                               UUID designId, Integer colonists) {
        return addShip(gameId, ownerPlayerId, starSystemId, turn, designId, colonists, 0);
    }

    /**
     * Новый корабль с опытом экипажа — п. 8: построенный колонией с космической академией
     * начинает обученным ({@link CrewRules#ACADEMY_START_XP}); со строкой того же проекта опыт
     * усредняется.
     */
    @Transactional
    public FleetEntity addShip(UUID gameId, UUID ownerPlayerId, UUID starSystemId, Integer turn,
                               UUID designId, Integer colonists, Integer experience) {
        FleetEntity fleet = fleetRepository
                .findByOwnerPlayerIdAndStarSystemIdAndTargetSystemIdIsNull(ownerPlayerId, starSystemId)
                .orElseGet(() -> {
                    FleetEntity created = new FleetEntity();
                    created.setGameId(gameId);
                    created.setOwnerPlayerId(ownerPlayerId);
                    created.setStarSystemId(starSystemId);
                    created.setShips(0);
                    created.setCreatedTurn(turn);
                    return created;
                });
        fleet.setShips(fleet.getShips() + 1);
        FleetEntity saved = fleetRepository.saveAndFlush(fleet);

        FleetShipEntity row = fleetShipRepository.findByFleetIdAndDesignId(saved.getId(), designId)
                .orElseGet(() -> {
                    FleetShipEntity created = new FleetShipEntity();
                    created.setFleetId(saved.getId());
                    created.setDesignId(designId);
                    created.setShips(0);
                    return created;
                });
        row.setExperience(CrewRules.merged(row.getExperience(), row.getShips(), experience, 1));
        row.setShips(row.getShips() + 1);
        row.setColonists(row.getColonists() + colonists);
        fleetShipRepository.save(row);
        return saved;
    }

    /**
     * Перелёт флота — п. 8: флот уходит в другую систему и оказывается там не сразу.
     * <p>
     * Приказ задаёт курс: флот покидает свою систему и идёт по прямой к цели столько ходов,
     * сколько выходит по расстоянию и скорости самого медленного его корабля. Пока он в
     * пути, его нет нигде — он не держит систему вылета и не разведывает систему
     * назначения; и то и другое случится в конце хода прибытия ({@link #arrive}).
     * <p>
     * Лететь можно к любой звезде партии, в том числе к неразведанной: разведать её
     * иначе нечем — п. 15. Но не дальше, чем позволяет топливо: дальность меряется от
     * ближайшей своей колонии — {@link com.sddnw.server.domain.enums.FuelTech}.
     * <p>
     * <b>Лететь может часть флота.</b> Пустой список кораблей — это весь флот; список —
     * отобранные игроком корабли по проектам. Отправить весь состав поимённо — то же самое,
     * что отправить флот целиком, поэтому такой запрос и считается целым перелётом: у
     * покинутой системы не должно оставаться пустого флота.
     * <p>
     * <b>Флоту в пути приказ отдать нельзя</b>, пока империя не изучит Hyperspace
     * Communications: связи с кораблями в подпространстве нет — п. 8. Кроме флота, отправленного в этот
     * ход, флота в пределах дальности базовых баков от родного мира (23.10.2026, решение хозяина
     * проекта) и флота у своей базы ({@code FlightRules.canOrder}).
     *
     * @param order сколько кораблей какого проекта уходит; пусто — весь флот
     */
    @Transactional
    public FleetGroupDto move(GameEntity game, PlayerEntity player, UUID fleetId,
                              UUID targetSystemId, List<FleetShipOrder> order) {
        FleetEntity fleet = fleetRepository.findById(fleetId)
                .orElseThrow(() -> new NotFoundException("fleet.notFound", fleetId));
        if (!fleet.getOwnerPlayerId().equals(player.getId())) {
            throw new ConflictException("fleet.notYours");
        }

        StarSystemEntity target = starSystemRepository.findById(targetSystemId)
                .orElseThrow(() -> new NotFoundException("system.notFound", targetSystemId));
        if (!target.getGame().getId().equals(game.getId())) {
            throw new ConflictException("system.otherGame");
        }
        if (targetSystemId.equals(fleet.getTargetSystemId())) {
            throw new ConflictException("fleet.alreadyHeading");
        }
        if (!Boolean.TRUE.equals(fleet.isInFlight()) && fleet.getStarSystemId().equals(targetSystemId)) {
            throw new ConflictException("fleet.alreadyThere");
        }
        /*
          Приказ этого хода ещё не исполнен (21.10.2026, баг хозяина проекта): флот, отправленный
          на текущем ходу, никуда не улетел — он стоит у звезды вылета, пока ход не передан. Указать
          ему звезду вылета значит отменить полёт: флот снова стоит там и сливается со своими.
        */
        if (sentThisTurn(game, fleet) && targetSystemId.equals(fleet.getOriginSystemId())) {
            fleet.setAutoExplore(Boolean.FALSE);
            return stayHome(game, fleet, technologies(player), combat(player));
        }

        // Свой приказ игрока снимает «разведывать самим» (backlog-promo, пункт 24): игрок
        // решил сам, куда лететь, и разведка не должна увести флот следующим ходом.
        fleet.setAutoExplore(Boolean.FALSE);

        Set<String> technologies = technologies(player);
        Combat combat = combat(player);
        /*
          Дальность меряется по тем кораблям, которые УХОДЯТ, — п. 8. Баки стоят на
          корабле, а не на империи, и флот, отправленный наполовину, летит по дальности
          уходящей половины: оставшиеся дома к делу не относятся, как не относятся они и
          к скорости строя.
        */
        List<FleetShipEntity> leaving = leaving(fleet, order);
        requireInRange(game, player, target, technologies, combat.rangePercent(leaving));

        if (Boolean.TRUE.equals(fleet.isInFlight())) {
            return redirect(game, fleet, target, technologies, combat);
        }

        Map<UUID, Integer> taken = split(fleet, order);
        FleetEntity flying = taken.isEmpty()
                ? depart(game, fleet, target, combat)
                : detach(game, player, fleet, target, taken, combat);

        log.info("Игрок {} отправил {} кораблей в систему {}: в пути до хода {}",
                player.getName(), flying.getShips(), target.getName(), flying.getArrivalTurn());
        return toDto(flying, fleetShipRepository.findAllByFleetIdOrderByIdAsc(flying.getId()), combat,
                systemNames(game.getId()), technologies);
    }

    /**
     * Списание кораблей со службы — п. 8, кнопка SCRAP окна Fleet Operations MOO II.
     * <p>
     * В оригинале это единственное место, откуда корабль убирают из строя, и убирают его
     * насовсем: устаревший фрегат не переделать в дредноут, его можно только списать.
     * Освободившееся место — не производство и не кредиты, а очки командования империи:
     * MOO II берёт по 10 кредитов за ход с каждого корабля сверх них, и списание лишнего
     * этот побор и снимает.
     * <p>
     * <b>Возврата за списанный корабль здесь нет</b>, и в оригинале его тоже нет: корабль
     * не разбирают на части, он просто перестаёт числиться. <i>Точка расширения:</i> очков
     * командования игра ещё не считает — {@code ShipStats.command()} у корабля есть, но
     * содержания флота за них не берут, — поэтому пока списание только освобождает флот
     * от балласта. Когда содержание появится, оно встанет в фазу производства, а это
     * действие не изменится.
     * <p>
     * Списывать можно и флот в пути: корабли уходят из строя, где бы ни были, — приказ
     * о роспуске это не смена курса, связь для него не нужна.
     *
     * @param order сколько кораблей какого проекта уходит из строя; пустым не бывает
     * @return флоты игрока заново: списанный целиком флот из списка исчезает
     */
    @Transactional
    public List<FleetGroupDto> scrap(PlayerEntity player, UUID fleetId, List<FleetShipOrder> order) {
        FleetEntity fleet = fleetRepository.findById(fleetId)
                .orElseThrow(() -> new NotFoundException("fleet.notFound", fleetId));
        if (!fleet.getOwnerPlayerId().equals(player.getId())) {
            throw new ConflictException("fleet.notYours");
        }

        Map<UUID, Integer> scrapped = requireShips(fleet, order);
        Integer removed = scrapped.values().stream().mapToInt(Integer::intValue).sum();

        for (Map.Entry<UUID, Integer> entry : scrapped.entrySet()) {
            FleetShipEntity row = fleetShipRepository
                    .findByFleetIdAndDesignId(fleet.getId(), entry.getKey())
                    .orElseThrow(() -> new ConflictException("fleet.noSuchDesign"));
            row.lose(entry.getValue());
            if (row.getShips() > 0) {
                fleetShipRepository.save(row);
            } else {
                fleetShipRepository.delete(row);
            }
        }

        fleet.setShips(fleet.getShips() - removed);
        if (fleet.getShips() <= 0) {
            // Флота без кораблей быть не должно: пустая строка осталась бы значком на
            // карте и живой целью для встреч.
            fleetRepository.delete(fleet);
        } else {
            fleetRepository.saveAndFlush(fleet);
        }

        log.info("Игрок {} списал {} кораблей флота {}", player.getName(), removed, fleetId);
        return fleetsOf(player);
    }

    /** Где стоит флот; пусто — летит или его нет. Для журнала отмены списания (пункт 74). */
    @Transactional(readOnly = true)
    public UUID standingSystemOf(UUID fleetId) {
        return fleetRepository.findById(fleetId)
                .filter(fleet -> fleet.getTargetSystemId() == null)
                .map(FleetEntity::getStarSystemId)
                .orElse(null);
    }

    /** Состав флота: строки по проектам кораблей — их спрашивают высадка и десант. */
    @Transactional(readOnly = true)
    public List<FleetShipEntity> shipsOf(UUID fleetId) {
        return fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleetId);
    }

    /**
     * Списывает с флота корабли, сделавшие своё дело, — п. 4.1, п. 12.
     * <p>
     * Колониальный корабль в MOO II разбирается на месте и становится частью новой
     * колонии, транспорт высаживает десант и назад не возвращается. Обратно во флот они
     * не встают, поэтому строка состава просто худеет, а вместе с ней уходит и увезённый
     * груз. Опустевший флот удаляется целиком: пустая строка осталась бы значком на карте
     * и живой целью для встреч.
     *
     * @param ships сколько кораблей этой строки высадилось
     */
    @Transactional
    public void discharge(FleetEntity fleet, FleetShipEntity row, Integer ships) {
        Integer left = row.getShips() - ships;
        if (left > 0) {
            // Груз уходит вместе с кораблями: у оставшихся он свой, посчитанный на корабль.
            Integer perShip = row.getColonists() / Math.max(1, row.getShips());
            row.setShips(left);
            row.setColonists(perShip * left);
            fleetShipRepository.save(row);
        } else {
            fleetShipRepository.delete(row);
        }

        fleet.setShips(fleet.getShips() - ships);
        if (fleet.getShips() <= 0) {
            fleetRepository.delete(fleet);
        } else {
            fleetRepository.saveAndFlush(fleet);
        }
    }

    /**
     * Смена курса на полпути — п. 8: с гиперпространственной связью везде, иначе только у своей
     * орбитальной базы ({@link FlightRules#canOrder}: связь тахионная — 3 пк, подпространственная —
     * 6, без связи — меньше парсека).
     * <p>
     * Путь считается заново от системы вылета: координат у флота в пути нет, есть только
     * маршрут и сроки. Это упрощение — приказ как будто догоняет корабли в точке входа в
     * подпространство, и оттуда они уходят к новой цели.
     */
    private FleetGroupDto redirect(GameEntity game, FleetEntity fleet, StarSystemEntity target,
                                   Set<String> technologies, Combat combat) {
        if (!Boolean.TRUE.equals(new Reach(game.getId(), fleet.getOwnerPlayerId(), technologies).orderable(fleet))) {
            throw new ConflictException("fleet.outOfReach");
        }
        FleetEntity flying = depart(game, fleet, target, combat);
        log.info("Флот {} перенаправлен в систему {}", fleet.getId(), target.getName());
        return toDto(flying, fleetShipRepository.findAllByFleetIdOrderByIdAsc(flying.getId()), combat,
                systemNames(game.getId()), technologies);
    }

    /**
     * Флот отправлен на ЭТОМ ходу — 21.10.2026: ход не передан, и корабли ещё у звезды вылета.
     * Такому флоту курс меняют и отменяют свободно, без правил связи: приказ ещё не исполнялся.
     */
    private boolean sentThisTurn(GameEntity game, FleetEntity fleet) {
        return Boolean.TRUE.equals(fleet.isInFlight()) && fleet.getDepartureTurn() != null
                && fleet.getDepartureTurn() >= game.getTurn();
    }

    /**
     * Отмена полёта, отданного на этом ходу: флот снова стоит у звезды вылета и, если там
     * остались свои корабли, вливается в них — в системе у игрока один флот (п. 8).
     */
    private FleetGroupDto stayHome(GameEntity game, FleetEntity fleet, Set<String> technologies, Combat combat) {
        UUID home = fleet.getOriginSystemId();
        FleetEntity standing = fleetRepository
                .findByOwnerPlayerIdAndStarSystemIdAndTargetSystemIdIsNull(fleet.getOwnerPlayerId(), home)
                .orElse(null);
        fleet.land(home);
        FleetEntity result = fleet;
        if (standing != null && !standing.getId().equals(fleet.getId())) {
            merge(fleet, standing);
            standing.setShips(standing.getShips() + fleet.getShips());
            // Имя — по тому же правилу, что при прилёте к своим (пункт 141).
            if (standing.getName() == null && fleet.getName() != null) {
                standing.setName(fleet.getName());
                standing.setBattlesWon(fleet.getBattlesWon());
                standing.setBattlesLost(fleet.getBattlesLost());
            }
            fleetRepository.delete(fleet);
            result = fleetRepository.saveAndFlush(standing);
        } else {
            result = fleetRepository.saveAndFlush(fleet);
        }
        log.info("Флот {} остался в системе вылета: полёт этого хода отменён", result.getId());
        return toDto(result, fleetShipRepository.findAllByFleetIdOrderByIdAsc(result.getId()), combat,
                systemNames(game.getId()), technologies);
    }

    /**
     * Задаёт курс всему флоту — п. 8.
     * <p>
     * Система вылета остаётся в {@code starSystemId}: по ней рисуется линия полёта, и по
     * ней же считается путь, если курс сменят на полпути.
     */
    private FleetEntity depart(GameEntity game, FleetEntity fleet, StarSystemEntity target, Combat combat) {
        setCourse(game, fleet, target, fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()), combat,
                navigator(fleet.getOwnerPlayerId(), fleet.getId()));
        return fleetRepository.saveAndFlush(fleet);
    }

    /**
     * Что из флота отправляют, если отправляют не всё.
     * <p>
     * Возвращает пустую карту, когда лететь должен весь флот: и если списка нет вовсе, и
     * если в списке оказался весь состав — тогда дробить нечего, и работает обычный
     * перелёт целиком.
     */
    private Map<UUID, Integer> split(FleetEntity fleet, List<FleetShipOrder> order) {
        if (order.isEmpty()) {
            return Map.of();
        }

        Map<UUID, Integer> taken = requireShips(fleet, order);
        Integer total = taken.values().stream().mapToInt(Integer::intValue).sum();
        if (total.equals(fleet.getShips())) {
            // Отобрали весь состав — это перелёт целиком, а не дробление.
            return Map.of();
        }
        return taken;
    }

    /**
     * Отобранные из флота корабли: проверяет, что такие в нём есть, и сводит вместе
     * повторы одного проекта.
     * <p>
     * Общая проверка для всех действий над частью флота — перелёта и списания: и там, и
     * там игрок отбирает корабли по проектам, и правило «больше, чем есть, не взять» у
     * них одно. Само решение, что делать с отобранным, остаётся за вызывающим.
     */
    private Map<UUID, Integer> requireShips(FleetEntity fleet, List<FleetShipOrder> order) {
        Map<UUID, Integer> available = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()).stream()
                .collect(Collectors.toMap(FleetShipEntity::getDesignId, FleetShipEntity::getShips));

        Map<UUID, Integer> taken = new LinkedHashMap<>();
        for (FleetShipOrder row : order) {
            Integer have = available.get(row.designId());
            if (have == null) {
                throw new ConflictException("fleet.noSuchDesign");
            }
            Integer want = taken.merge(row.designId(), row.ships(), Integer::sum);
            if (want > have) {
                throw new ConflictException("fleet.notEnoughShips", want, have);
            }
        }
        return taken;
    }

    /**
     * Отделяет отобранные корабли и отправляет их в путь — п. 8.
     * <p>
     * Отправивший флот остаётся на месте с тем, что не улетело, а ушедшие корабли заводят
     * свой флот — сразу в пути. Так и получаются два флота одного игрока в одной системе:
     * один стоит, второй уходит. Числа флота и его состав правятся вместе: расходиться им
     * нельзя.
     * <p>
     * Курс новому флоту ставится до первой записи в базу: пока цель не проставлена, флот
     * считается стоящим, а стоящий флот игрока в системе может быть только один.
     */
    private FleetEntity detach(GameEntity game, PlayerEntity player, FleetEntity fleet,
                               StarSystemEntity target, Map<UUID, Integer> taken, Combat combat) {
        Integer moved = taken.values().stream().mapToInt(Integer::intValue).sum();

        List<FleetShipEntity> leaving = new ArrayList<>(taken.size());
        for (Map.Entry<UUID, Integer> entry : taken.entrySet()) {
            FleetShipEntity row = fleetShipRepository
                    .findByFleetIdAndDesignId(fleet.getId(), entry.getKey())
                    .orElseThrow(() -> new ConflictException("fleet.noSuchDesign"));
            int carried = row.lose(entry.getValue());
            if (row.getShips() > 0) {
                fleetShipRepository.save(row);
            } else {
                fleetShipRepository.delete(row);
            }
            FleetShipEntity gone = new FleetShipEntity();
            gone.setDesignId(entry.getKey());
            gone.setShips(entry.getValue());
            // Десант и поселенцы улетают на своих кораблях: прежде отделившийся отряд
            // транспортов уходил пустым, а весь груз оставался на месте.
            gone.setColonists(carried);
            leaving.add(gone);
        }
        fleet.setShips(fleet.getShips() - moved);
        fleetRepository.saveAndFlush(fleet);

        FleetEntity flying = new FleetEntity();
        flying.setGameId(game.getId());
        flying.setOwnerPlayerId(player.getId());
        flying.setStarSystemId(fleet.getStarSystemId());
        flying.setShips(moved);
        flying.setCreatedTurn(game.getTurn());
        // Штурман остаётся с тем флотом, к которому приписан: отделившийся отряд уходит
        // без него, и складывать пространство ему некому — п. 6.
        setCourse(game, flying, target, leaving, combat, 0);
        FleetEntity saved = fleetRepository.saveAndFlush(flying);

        for (FleetShipEntity row : leaving) {
            row.setFleetId(saved.getId());
            fleetShipRepository.save(row);
        }
        return saved;
    }

    /**
     * Курс и сроки: сколько ходов флот идёт от своей системы до цели — п. 8.
     * <p>
     * Скорость берётся по самому медленному кораблю уходящего состава, а не всего флота:
     * летят именно эти корабли, и равняться на отставших, которые остались дома, не за что.
     *
     * @param navigatorParsecs надбавка «Штурмана» к скорости флота — п. 6: он служит на
     *                         флоте, и его парсеки прибавляются самому медленному кораблю
     */
    private void setCourse(GameEntity game, FleetEntity fleet, StarSystemEntity target,
                           List<FleetShipEntity> leaving, Combat combat,
                           Integer navigatorParsecs) {
        StarSystemEntity origin = starSystemRepository.findById(fleet.getStarSystemId())
                .orElseThrow(() -> new NotFoundException("system.notFound", fleet.getStarSystemId()));
        Double distance = flightRules.distanceParsecs(origin.getXParsec(), origin.getYParsec(),
                target.getXParsec(), target.getYParsec());
        // Врата (Physics, перенос MOO II) — у каждой колонии владельца: звёздные дают ход между
        // колониями, прыжковые — разгон от своей колонии.
        Integer turns = flightRules.travelTurns(distance, combat.speed(leaving) + navigatorParsecs,
                technologies(fleet.getOwnerPlayerId()), colonyIn(origin, fleet.getOwnerPlayerId()),
                colonyIn(target, fleet.getOwnerPlayerId()), interdictor(target, fleet.getOwnerPlayerId()));

        fleet.setOriginSystemId(origin.getId());
        fleet.setTargetSystemId(target.getId());
        fleet.setDepartureTurn(game.getTurn());
        // Гиперпространственный шторм (п. 11.1, событие MOO II): в прыжок уходят, когда он стихнет.
        fleet.setArrivalTurn(game.getTurn() + turns + fluxDelay(game));
    }

    /**
     * Надбавка «Штурмана» этому флоту, парсеков за ход, — п. 6.
     * <p>
     * До места службы офицер добирается пять ходов, и пока не добрался — не считается:
     * это уже решено в {@link LeaderBonusService}, здесь остаётся только спросить.
     */
    private Integer navigator(UUID ownerPlayerId, UUID fleetId) {
        return leaderBonuses.of(ownerPlayerId).fleetValue(fleetId, "NAVIGATOR");
    }

    /**
     * Скорость каждого проекта партии — п. 8: одной выборкой на весь ход.
     * <p>
     * Нужна приказам ИИ (п. 15): их отдаётся несколько за ход, а спрашивать скорость по
     * флоту — та же выборка «на игрока» внутри посчитанного хода, от которой ушёл
     * {@code TurnContext}.
     *
     * @param races расы владельцев: надпространственная раса складывает пространство
     *              для всего своего флота — п. 7
     */
    @Transactional(readOnly = true)
    public Map<UUID, Integer> designSpeeds(UUID gameId, Map<UUID, RaceEffects> races) {
        return designSpeeds(shipDesignService.designsOfGame(gameId).values(), races);
    }

    /** То же по проектам, уже вычитанным вызывающим, — фаза ИИ берёт их своей выборкой. */
    public Map<UUID, Integer> designSpeeds(Collection<ShipDesignEntity> designs, Map<UUID, RaceEffects> races) {
        Map<UUID, List<ShipDesignRules.Item>> items = shipDesignService.itemsOf(designs);

        Map<UUID, Integer> speeds = new HashMap<>(designs.size());
        for (ShipDesignEntity design : designs) {
            RaceEffects race = races.getOrDefault(design.getOwnerPlayerId(), RaceEffects.NONE);
            Integer speed = shipDesignRules.stats(
                    shipCatalog.hull(design.getHullCode()),
                    items.getOrDefault(design.getId(), List.of()),
                    race).speed();
            speeds.put(design.getId(), Math.max(1, speed + race.shipSpeedParsecs()));
        }
        return speeds;
    }

    /**
     * Отправляет ЧАСТЬ флота — п. 8, п. 12: отобранные корабли уходят своим флотом, остальные
     * остаются. Так ИИ уводит транспорты к цели десанта, не забирая гарнизон: новый транспорт
     * встаёт в стоящий флот системы, и прежде с ним улетал весь гарнизон (проверка наземного
     * боя ИИ, 03.10.2026). Груз уходит вместе с кораблями ({@code FleetShipEntity.lose}).
     * <p>
     * Приказ сверяется с тем, что во флоте есть СЕЙЧАС: ИИ отдаёт его по составу, прочитанному
     * в начале хода, а тем же ходом транспорты могли уже высадиться и уйти из флота. Без
     * сверки отделение несуществующих транспортов роняло конец хода целиком (партии ИИ,
     * 03.10.2026). Отделять нечего — {@code null}, и решает вызывающий.
     */
    @Transactional
    public FleetEntity dispatchPart(GameEntity game, PlayerEntity player, FleetEntity fleet,
                                    StarSystemEntity target, Map<UUID, Integer> taken) {
        Map<UUID, Integer> present = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()).stream()
                .collect(Collectors.toMap(FleetShipEntity::getDesignId, FleetShipEntity::getShips, Integer::sum));
        Map<UUID, Integer> real = new LinkedHashMap<>();
        taken.forEach((design, ships) -> {
            int have = present.getOrDefault(design, 0);
            if (have > 0) {
                real.put(design, Math.min(have, ships));
            }
        });
        if (real.isEmpty()) {
            return null;
        }
        return detach(game, player, fleet, target, real, combat(player));
    }

    /**
     * Приказ флоту из конца хода — п. 15: тем же курсом, что и приказ игрока, но по уже
     * загруженным данным.
     * <p>
     * Проверок дальности и чужого флота здесь нет: их делает тот, кто отдаёт приказ, — у
     * ИИ это {@code AiEmpireService}, и делает он это по той же карте, что уже загружена
     * ходом. Ходить в базу за системой вылета и за составом флота ради каждого приказа
     * значило бы сбрасывать туда весь посчитанный ход.
     *
     * @param speedParsecs скорость самого медленного корабля флота, парсеков за ход
     */
    @Transactional
    public void dispatch(GameEntity game, FleetEntity fleet, StarSystemEntity origin,
                         StarSystemEntity target, Integer speedParsecs, Set<String> technologies,
                         Integer interdictorRadius) {
        Double distance = flightRules.distanceParsecs(origin.getXParsec(), origin.getYParsec(),
                target.getXParsec(), target.getYParsec());
        Integer turns = flightRules.travelTurns(distance,
                speedParsecs + navigator(fleet.getOwnerPlayerId(), fleet.getId()), technologies,
                colonyIn(origin, fleet.getOwnerPlayerId()), colonyIn(target, fleet.getOwnerPlayerId()),
                interdictorRadius);

        fleet.setOriginSystemId(origin.getId());
        fleet.setTargetSystemId(target.getId());
        fleet.setDepartureTurn(game.getTurn());
        // Гиперпространственный шторм (п. 11.1, событие MOO II): в прыжок уходят, когда он стихнет.
        fleet.setArrivalTurn(game.getTurn() + turns + fluxDelay(game));
        fleetRepository.save(fleet);
        activity.record(game.getId(), fleet.getOwnerPlayerId(), EmpireActivityService.FLIGHT);
    }

    /**
     * Флоты, которым пора прийти, — п. 8. Вызывается фазой прибытия в конце хода, до фазы
     * встреч: пришедший флот должен встретить чужой в той же системе тем же ходом.
     * <p>
     * Сравнение идёт со <b>следующим</b> ходом: фаза работает в конце хода N, а игрок
     * увидит её работу на ходу N + 1 — на него и назначено прибытие ближайшего перелёта.
     */
    @Transactional
    public void arrive(TurnContext context) {
        List<FleetEntity> inFlight =
                fleetRepository.findAllByGameIdAndTargetSystemIdIsNotNull(context.game().getId());
        if (inFlight.isEmpty()) {
            return;
        }

        Integer arrivedBy = context.turn() + 1;
        Map<UUID, StarSystemEntity> systems = context.systems().stream()
                .collect(Collectors.toMap(StarSystemEntity::getId, Function.identity()));
        Map<UUID, PlayerEntity> players = playersById(context.players());

        // ПОРЯДОК ЗДЕСЬ — ЧАСТЬ ПРАВИЛ, а не удобство чтения: первому пришедшему достаётся
        // и сторожевое чудище системы, и минное поле Артемиды, а второй входит уже в
        // расчищенную систему. Выборка порядка не задаёт (база отдаёт строки так, как они
        // лежат, а лежат они по-разному — ход сам их и правит), поэтому его задаём мы, и
        // ключами, выведенными из зерна партии, — см. GameOrder.fleets.
        Map<UUID, String> systemNames = new HashMap<>();
        systems.forEach((id, system) -> systemNames.put(id, system.getName()));
        Map<UUID, Integer> slots = new HashMap<>();
        players.forEach((id, player) -> slots.put(id, player.getSlot()));
        List<FleetEntity> flying = inFlight.stream()
                .sorted(GameOrder.fleets(systemNames, slots))
                .toList();

        for (FleetEntity fleet : flying) {
            if (fleet.getArrivalTurn() > arrivedBy) {
                continue;
            }
            StarSystemEntity target = systems.get(fleet.getTargetSystemId());
            PlayerEntity owner = players.get(fleet.getOwnerPlayerId());
            if (target == null || owner == null) {
                continue;
            }
            if (Boolean.TRUE.equals(monster(context, fleet, target, owner))) {
                continue;
            }
            if (Boolean.TRUE.equals(mines(context, fleet, target, owner))) {
                continue;
            }
            land(context, fleet, target, owner);
        }
    }


    /**
     * Космическое чудище встречает флот — п. 11.1.
     * <p>
     * В MOO II чудище сидит в системе и нападает на всякий вошедший флот. Оно никуда не
     * летит и ничего не захватывает: это препятствие, а не империя. Система с чудищем
     * закрыта для расселения, пока оно живо, — оттого хорошая планета за спиной у дракона
     * и стоит дороже такой же в чистом поле.
     * <p>
     * <b>Здесь — только империи ИИ.</b> У человека чудище выходит на тактическое поле
     * ({@code MonsterBattleService}, фаза прибытия зовёт его сразу после этой выборки):
     * встреча с драконом, ради которой игрок и копил флот, не должна проходить мимо него
     * строкой отчёта. Соседям поле боя ни к чему — они решают свои бои быстрым счётом, и
     * с чудищем тоже, — а сила у обоих путей одна и та же, так что исход не зависит от
     * того, кто пришёл.
     * <p>
     * <b>Быстрый счёт.</b> Чья сила больше, тот и победил, а
     * проигравший платит по силе противника. Флот сильнее сторожа — сторож гибнет, а флот
     * теряет корабли соразмерно его силе; слабее — флот гибнет целиком, но рану оставляет,
     * и следующий придёт на ослабевшего. Так система с драконом однажды всё же
     * открывается, а с амёбой — с первого раза.
     * <p>
     * Потери считаются <b>слабейшими кораблями</b>: чудище рвёт то, что подвернулось, а
     * различать корпуса в бою без поля нечем. Это та же реконструкция, что у мин.
     *
     * @return {@code true} — флот погиб целиком и садиться больше нечему
     */
    private Boolean monster(TurnContext context, FleetEntity fleet, StarSystemEntity target,
                            PlayerEntity owner) {
        if (!Boolean.TRUE.equals(target.hasLiveMonster())) {
            return Boolean.FALSE;
        }
        if (!Boolean.TRUE.equals(presence.aiDriven(owner))) {
            // Флот человека садится в системе и дерётся сам: бой заводит фаза прибытия
            // сразу после этого — п. 8, п. 11.1.
            return Boolean.FALSE;
        }
        SpaceMonster kind = target.getMonster();
        int guard = target.getMonsterStrength();
        int power = power(fleet, owner);

        if (power > guard) {
            // Сторож убит. Флот платит по его силе: чем крупнее чудище, тем дороже победа.
            int lost = losses(fleet, owner, guard, power);
            target.setMonster(null);
            target.setMonsterStrength(null);
            context.report().add(owner.getId(), "MONSTER",
                    new MessageKey("turn.monster.killedBy", kind, target.getName(), lost,
                            power, guard),
                    target.getId(), null);
            activity.record(context.game().getId(), owner.getId(), EmpireActivityService.MONSTER);
            log.info("Флот империи {} убил чудище {} в системе {}, потеряв {} кораблей",
                    owner.getName(), kind.getLabel(), target.getName(), lost);
            // Видел своими глазами, что сторожа больше нет (п. 15, туман войны).
            intelService.sawMonster(context.game().getId(), owner.getId(), target, context.turn());
            return fleet.getShips() <= 0;
        }

        // Флот слабее: он гибнет, но сторож слабеет на его силу.
        int left = Math.max(1, guard - power);
        target.setMonsterStrength(left);
        int lost = losses(fleet, owner, power, power);
        context.report().add(owner.getId(), "MONSTER",
                new MessageKey("turn.monster.repelledBy", kind, target.getName(), lost,
                        power, guard),
                target.getId(), null);
        log.info("Чудище {} в системе {} отбило флот империи {} (осталось силы {})",
                kind.getLabel(), target.getName(), owner.getName(), left);
        // Отбитый флот систему всё же ВИДЕЛ — и она для него разведана (трек техдолга,
        // пункт 23). Прежде бой на подлёте шёл ДО разведки, система оставалась «белым
        // пятном», и разведка ИИ слала туда корабль за кораблём: в одной партии — десятки
        // погибших поодиночке флотов у дракона, гидры и амёбы. У человека так и было всегда:
        // его флот садится, разведывает и только потом дерётся на поле (фаза прибытия), —
        // правило теперь одно на обоих. Разведанную систему разведка не выбирает
        // ({@code AiEmpireService.unexplored}), а селиться под сторожем и так нельзя.
        explore(context.game(), owner, target, Boolean.FALSE);
        // И сторожа запомнил таким, каким застал (п. 15): глаз в системе к концу хода у
        // разбитого флота не остаётся, и без этой записи чудище исчезло бы с его карты.
        intelService.sawMonster(context.game().getId(), owner.getId(), target, context.turn());
        return fleet.getShips() <= 0;
    }

    /**
     * Сколько кораблей флот теряет, заплатив долей своей силы: слабейшими и по одному.
     * <p>
     * Проекты и их характеристики спрашиваются здесь, один раз на бой, а не внутри
     * {@link #loseWeakest} на каждый погибший корабль: это фаза прибытия, и выборка на
     * корабль стоила бы ходу дороже самого боя.
     */
    private Integer losses(FleetEntity fleet, PlayerEntity owner, int paid, int power) {
        if (power <= 0 || fleet.getShips() <= 0) {
            return 0;
        }
        Map<UUID, ShipStats> stats = shipDesignService.statsOf(owner);
        Map<UUID, ShipDesignEntity> designs = shipDesignService.allDesignsOf(owner);
        int share = Math.min(fleet.getShips(), Math.max(1, fleet.getShips() * paid / power));
        int lost = 0;
        for (int i = 0; i < share; i++) {
            lost += loseWeakest(fleet, stats, designs);
        }
        return lost;
    }

    /**
     * Сеть Артемиды — п. 11: минное поле вокруг всей системы бьёт флот НА ПОДЛЁТЕ.
     * <p>
     * «A gigantic spherical network of high-yield mines that surrounds an entire planetary
     * system. When a ship collides with a mine it suffers damage to its armor and internal
     * systems» — и в оригинале флот проходит через неё ДО боя, а не в бою.
     * <p>
     * <b>Реконструкция — мера урона.</b> Урона по корпусу вне боя игра не считает вовсе:
     * флот хранится числом кораблей по проектам, и «поцарапанного» корабля в нём нет.
     * Поэтому мины выражены гибелью ОДНОГО корабля за приход — слабейшего из тех, что
     * пришли. Так сохранено главное: минное поле — это потеря, а не задержка, и большой
     * флот проходит его легче, чем горстка фрегатов.
     * <p>
     * Своих мины не трогают, союзников тоже: сеть ставят вокруг своей системы, и правило
     * тут то же, что у нападения, — договор держит руки связанными.
     *
     * @return {@code true} — флот погиб целиком и садиться больше нечему
     */
    private Boolean mines(TurnContext context, FleetEntity fleet, StarSystemEntity target,
                          PlayerEntity owner) {
        UUID minerId = context.colonies().stream()
                .filter(colony -> target.getId().equals(context.systemOf(colony)))
                .filter(colony -> colony.getOwnerPlayerId() != null
                        && !colony.getOwnerPlayerId().equals(owner.getId()))
                .filter(colony -> context.colonyContext().buildings(colony).stream()
                        .anyMatch(building -> OrbitalDefenceRules.ARTEMIS_NET.equals(building.code())))
                .map(PlanetEntity::getOwnerPlayerId)
                .findFirst()
                .orElse(null);
        if (minerId == null || Boolean.TRUE.equals(peaceBound(owner.getId(), minerId))) {
            return Boolean.FALSE;
        }

        Integer lost = loseWeakest(fleet, shipDesignService.statsOf(owner),
                shipDesignService.allDesignsOf(owner));
        if (lost <= 0) {
            return Boolean.FALSE;
        }
        // Чья сеть — называется (backlog-promo, пункт 6): потеря корабля «на подходе» без
        // имени хозяина мин читается как каприз игры, а не как оборона соседа.
        String miner = context.players().stream()
                .filter(one -> one.getId().equals(minerId))
                .map(PlayerEntity::getName)
                .findFirst()
                .orElse("");
        context.report().add(owner.getId(), "MINES",
                new MessageKey("turn.mines.hitBy", target.getName(), lost, miner,
                        CatalogTexts.building(OrbitalDefenceRules.ARTEMIS_NET)),
                target.getId(), null);
        context.report().add(minerId, "MINES",
                new MessageKey("turn.mines.caught", target.getName(), lost), target.getId(), null);
        log.info("Минное поле системы {} уничтожило {} корабль флота империи {}",
                target.getName(), lost, owner.getName());
        return fleet.getShips() <= 0;
    }

    /**
     * Приказ «разведывать самим» — backlog-promo, пункт 24.
     * <p>
     * Разведчики, долетев, стояли, и ничто об этом не напоминало: новичок не возвращался к
     * ним по пять ходов, и партия затихала. С приказом флот ходит сам: включённый, он тут же
     * летит к ближайшему белому пятну, а затем — в конце каждого хода, как встанет
     * ({@link #continueExploring}). Пятна выбираются по тому же правилу дальности, что и
     * приказ игрока, и мимо тех, куда уже летит другой свой флот: в системе у игрока стоит
     * один флот, и двое прилетевших слились бы.
     */
    @Transactional
    public FleetGroupDto autoExplore(GameEntity game, PlayerEntity player, UUID fleetId, Boolean on) {
        FleetEntity fleet = fleetRepository.findById(fleetId)
                .orElseThrow(() -> new NotFoundException("fleet.notFound", fleetId));
        if (!fleet.getOwnerPlayerId().equals(player.getId())) {
            throw new ConflictException("fleet.notYours");
        }
        Combat combat = combat(player);
        if (!Boolean.TRUE.equals(on) || Boolean.TRUE.equals(fleet.isInFlight())) {
            fleet.setAutoExplore(on);
            fleetRepository.saveAndFlush(fleet);
            return toDto(fleet, fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()), combat,
                    systemNames(game.getId()), technologies(player));
        }
        /*
          Разведывают БОЕВЫЕ корабли (backlog-promo, пункт 28): колониальный корабль и
          транспорт летят по делу. А у игрока в системе стоит один флот, и стартовые
          разведчики стоят вместе с колониальным кораблём, — поэтому из смешанного флота
          приказ отделяет боевые корабли сам, как это сделал бы игрок, отобрав их вручную.
        */
        // Правило то же, что у состава флота для экрана (ships): проект ищется и вне проектов хозяина, а
        // корабль без проекта вовсе — боевой. Иначе окно показывало кнопку, а сервер отказывал (05.11.2026).
        List<FleetShipEntity> rows = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId());
        Map<UUID, ShipDesignEntity> strays = strays(rows, combat);
        Map<UUID, Integer> warships = new java.util.LinkedHashMap<>();
        for (FleetShipEntity row : rows) {
            ShipDesignEntity design = combat.designs().getOrDefault(row.getDesignId(), strays.get(row.getDesignId()));
            if ((design == null || design.getRole() == ShipRole.WARSHIP) && row.getShips() > 0) {
                warships.merge(row.getDesignId(), row.getShips(), Integer::sum);
            }
        }
        if (warships.isEmpty()) {
            throw new ConflictException("fleet.noScouts");
        }
        StarSystemEntity next = nextUnexplored(game, player, fleet);
        if (next == null) {
            throw new ConflictException("fleet.nothingToExplore");
        }
        int scouts = warships.values().stream().mapToInt(Integer::intValue).sum();
        FleetEntity flying = scouts < fleet.getShips()
                ? detach(game, player, fleet, next, warships, combat)
                : depart(game, fleet, next, combat);
        flying.setAutoExplore(Boolean.TRUE);
        fleetRepository.saveAndFlush(flying);
        return toDto(flying, fleetShipRepository.findAllByFleetIdOrderByIdAsc(flying.getId()), combat,
                systemNames(game.getId()), technologies(player));
    }

    /**
     * Конец хода: флоты с приказом «разведывать самим», которые стоят, летят дальше — к
     * ближайшему белому пятну. Идёт в фазе прибытия, после посадки: вставший этим ходом
     * разведчик уходит следующим же. Флот в системе под чудищем остаётся — у человека там
     * бой на поле, и улетать посреди него некуда. Разведывать нечего — приказ гаснет, и
     * игрок узнаёт об этом строкой итогов.
     * <p>
     * Выборки здесь — на флот с приказом, а не на игрока: таких флотов считанные единицы.
     */
    @Transactional
    public void continueExploring(TurnContext context) {
        List<FleetEntity> scouts = fleetRepository
                .findAllByGameIdAndAutoExploreTrueAndTargetSystemIdIsNull(context.game().getId()).stream()
                .sorted(Comparator.comparing(FleetEntity::getCreatedTurn))
                .toList();
        if (scouts.isEmpty()) {
            return;
        }
        Map<UUID, PlayerEntity> players = playersById(context.players());
        Map<UUID, StarSystemEntity> systems = context.systems().stream()
                .collect(Collectors.toMap(StarSystemEntity::getId, Function.identity()));
        for (FleetEntity fleet : scouts) {
            PlayerEntity owner = players.get(fleet.getOwnerPlayerId());
            StarSystemEntity here = systems.get(fleet.getStarSystemId());
            if (owner == null || here == null || Boolean.TRUE.equals(here.hasLiveMonster())) {
                continue;
            }
            StarSystemEntity next = nextUnexplored(context.game(), owner, fleet);
            if (next == null) {
                fleet.setAutoExplore(Boolean.FALSE);
                fleetRepository.save(fleet);
                context.report().add(owner.getId(), "FLEET",
                        new MessageKey("turn.fleet.exploreDone", here.getName()), here.getId(), null);
                continue;
            }
            depart(context.game(), fleet, next, combat(owner));
        }
    }

    /**
     * Ближайшая неразведанная система в пределах дальности ЭТОГО флота, куда не летит другой
     * свой флот. Особую звезду под Стражем пропускает: её сторожа видно всем, и разведчик
     * погиб бы на подлёте, не открыв её (тот же обход, что у ИИ, backlog-promo, пункт 3).
     */
    private StarSystemEntity nextUnexplored(GameEntity game, PlayerEntity player, FleetEntity fleet) {
        List<FleetShipEntity> rows = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId());
        Integer range = flightRules.rangeParsecs(technologies(player), combat(player).rangePercent(rows));
        Set<UUID> reachable = reachableSystems(game, player, range);
        List<StarSystemEntity> systems = starSystemRepository
                .findAllByGameIdWithPlanets(game.getId()).stream()
                .sorted(GameOrder.SYSTEMS)
                .toList();
        Set<UUID> explored = explorationService.exploredBy(systems, player);
        Set<UUID> heading = fleetRepository.findAllByGameIdAndTargetSystemIdIsNotNull(game.getId()).stream()
                .filter(other -> other.getOwnerPlayerId().equals(player.getId()))
                .map(FleetEntity::getTargetSystemId)
                .collect(Collectors.toSet());
        StarSystemEntity origin = systems.stream()
                .filter(system -> system.getId().equals(fleet.getStarSystemId()))
                .findFirst()
                .orElse(null);
        if (origin == null) {
            return null;
        }
        return systems.stream()
                .filter(system -> reachable.contains(system.getId()))
                .filter(system -> !explored.contains(system.getId()))
                .filter(system -> !heading.contains(system.getId()))
                .filter(system -> !system.getId().equals(origin.getId()))
                .filter(system -> !(Boolean.TRUE.equals(system.getSpecial())
                        && Boolean.TRUE.equals(system.hasLiveMonster())))
                .min(Comparator.comparingDouble(system -> distanceSquared(origin, system)))
                .orElse(null);
    }

    /**
     * Флот пришёл: встаёт в строй со своим же флотом, если тот в системе уже был, и
     * разведывает систему — п. 15. О прибытии рассказывается в итогах хода: приказ был
     * отдан несколько ходов назад, и без строчки в отчёте игрок заметил бы его исполнение
     * разве что случайно, по значку на карте.
     */
    private void land(TurnContext context, FleetEntity fleet, StarSystemEntity target, PlayerEntity owner) {
        Integer ships = fleet.getShips();
        Boolean scouting = Boolean.TRUE.equals(fleet.getAutoExplore());
        FleetEntity standing = fleetRepository
                .findByOwnerPlayerIdAndStarSystemIdAndTargetSystemIdIsNull(owner.getId(), target.getId())
                .orElse(null);
        if (standing == null) {
            fleet.land(target.getId());
            fleetRepository.saveAndFlush(fleet);
        } else {
            standing.setShips(standing.getShips() + ships);
            // Имя и счёт — того, к кому присоединились (пункт 141); безымянный гарнизон берёт
            // имя пришедшего, иначе история названного флота пропала бы у первой же своей звезды.
            if (standing.getName() == null && fleet.getName() != null) {
                standing.setName(fleet.getName());
                standing.setBattlesWon(fleet.getBattlesWon());
                standing.setBattlesLost(fleet.getBattlesLost());
            }
            fleetRepository.saveAndFlush(standing);
            merge(fleet, standing);
            fleetRepository.delete(fleet);
        }

        explore(context.game(), owner, target, scouting);
        context.report().add(owner.getId(), "FLEET_ARRIVED",
                new MessageKey("turn.fleet.arrived", ships, target.getName()),
                target.getId(), null);
        log.info("Флот игрока {} ({} кораблей) прибыл в систему {}",
                owner.getName(), ships, target.getName());
    }

    /**
     * Приход в неизвестную систему — единственный способ её разведать (п. 15). Знакомства
     * он не даёт: в MOO II контакт возникает только по дальности (DiplomacyService).
     * <p>
     * Разведку флота на приказе «разведывать самим» событие называет своим ключом
     * ({@code turn.fleet.exploredAuto}, field-backlog, пункт 164): по нему клиент не открывает
     * экран системы сам — приказ и значит «не хочу следить», — а оставляет строку итогов.
     */
    private void explore(GameEntity game, PlayerEntity player, StarSystemEntity target, Boolean scouting) {
        if (Boolean.TRUE.equals(explorationService.isExplored(player, target.getId()))) {
            return;
        }
        explorationService.exploreBy(player, target, game.getTurn());
        playerEvents.record(game.getId(), player.getId(), game.getTurn(), "EXPLORATION",
                new MessageKey(Boolean.TRUE.equals(scouting) ? "turn.fleet.exploredAuto" : "turn.fleet.explored",
                        target.getName()), target.getId(), null);
        // Наследие ушедшей цивилизации достаётся тому, кто ДОЛЕТЕЛ, а не тому, кто
        // поселился (п. 4.1), поэтому награда стоит здесь — в единственном месте, где
        // система становится разведанной.
        // Там же таймер жалости и весть о находке (backlog-promo, пункты 36 и 33).
        findReward.explored(game, player, target);
    }

    /** Переносит состав улетающего флота в тот, к которому он присоединился. */
    private void merge(FleetEntity from, FleetEntity into) {
        for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdOrderByIdAsc(from.getId())) {
            FleetShipEntity target = fleetShipRepository
                    .findByFleetIdAndDesignId(into.getId(), row.getDesignId())
                    .orElse(null);
            if (target == null) {
                row.setFleetId(into.getId());
                fleetShipRepository.save(row);
                continue;
            }
            // Вместе с кораблями — их груз: прежде слияние прибавляло только корабли, и
            // шесть транспортов, вставших к двум, давали восемь кораблей с десантом двух.
            target.absorb(row);
            fleetShipRepository.save(target);
            fleetShipRepository.delete(row);
        }
    }

    /**
     * Инициатива флота — п. 8: кто при встрече решает первым.
     * <p>
     * Сила флота, помноженная на скорость его кораблей. Реконструкция: очередь хода в бою
     * MOO II задаёт тактическая сцена, которой в игре ещё нет, а решать очередь встречи
     * чем-то надо. Быстрый флот навязывает бой, сильный его выдерживает — обе стороны
     * дела попадают в одно число.
     */
    public Integer initiative(Integer power, Integer speed) {
        return power * Math.max(1, speed);
    }

    /**
     * Сила флота игрока — п. 8: сумма боевых сил его кораблей. Спрашивают встречи флотов
     * и бой.
     */
    @Transactional(readOnly = true)
    public Integer power(FleetEntity fleet, PlayerEntity owner) {
        return combat(owner).power(fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()), fleet.getShips());
    }

    /**
     * Сторона боя слагаемыми силы — field-backlog, пункт 102: корабли (и платформы обороны),
     * залп, прочность, сильнейший щит и сильнейший выстрел — из тех же характеристик проектов,
     * из которых {@link #power} считает силу. Гражданские корабли в бой не выходят и здесь не
     * считаются. Сама сила передаётся готовой: она уже посчитана для боя, и второго подсчёта
     * быть не должно.
     */
    @Transactional(readOnly = true)
    public BattleLeverRules.Side side(PlayerEntity owner, FleetEntity fleet, List<UUID> platforms, Integer power) {
        Combat combat = combat(owner);
        Map<UUID, Integer> units = new java.util.LinkedHashMap<>();
        if (fleet != null) {
            for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId())) {
                if (Boolean.TRUE.equals(combat.combatShip(row.getDesignId())) && row.getShips() > 0) {
                    units.merge(row.getDesignId(), row.getShips(), Integer::sum);
                }
            }
        }
        platforms.forEach(platform -> units.merge(platform, 1, Integer::sum));
        int ships = 0;
        int attack = 0;
        int endurance = 0;
        int shield = 0;
        int best = 0;
        for (Map.Entry<UUID, Integer> unit : units.entrySet()) {
            ShipStats stats = combat.stats().get(unit.getKey());
            if (stats == null) {
                continue;
            }
            int count = unit.getValue();
            ships += count;
            attack += stats.attack() * count;
            endurance += (stats.structure() + stats.armour() + stats.shield()) * count;
            // Разбор поражения сравнивает с лучшим выстрелом класс щита — то, что щит срезает
            // с КАЖДОГО удара, а не его запас (п. 8).
            shield = Math.max(shield, stats.shieldClass() == null ? 0 : stats.shieldClass());
            for (ShipDesignRules.Item item : combat.items().getOrDefault(unit.getKey(), List.of())) {
                if (item.component().slot() == ShipComponentSlot.WEAPON
                        && item.component().weaponKind() != com.sddnw.server.domain.enums.WeaponKind.BOMB) {
                    best = Math.max(best, item.damage());
                }
            }
        }
        return new BattleLeverRules.Side(ships, attack, endurance, shield, best, power);
    }

    /**
     * Сила нескольких флотов одного хозяина по уже вычитанному составу — п. 8.
     * <p>
     * Для ИИ, который решает изнутри посчитанного хода, идти ли на Стража Wardenhold
     * (backlog-promo, пункт 3): состав флотов он держит сам, и вычитывать его заново на
     * каждый флот значило бы выборку «на флот» внутри хода. Боевой контекст собирается
     * ОДИН раз на хозяина. Мера та же, что у {@link #power} — ею флот и бьётся с чудищем.
     */
    public Map<UUID, Integer> powers(PlayerEntity owner, List<FleetEntity> fleets,
                                     Map<UUID, List<FleetShipEntity>> composition) {
        if (fleets.isEmpty()) {
            return Map.of();
        }
        Combat combat = combat(owner);
        Map<UUID, Integer> powers = new java.util.HashMap<>();
        for (FleetEntity fleet : fleets) {
            powers.put(fleet.getId(),
                    combat.power(composition.getOrDefault(fleet.getId(), List.of()), fleet.getShips()));
        }
        return powers;
    }

    /**
     * Совокупная боевая сила империи — п. 8: сумма сил всех её флотов.
     * <p>
     * По ней ИИ решает, нападать ли (п. 15): в MOO II агрессивный правитель «нападёт, как
     * только окажется в выгодном положении», а выгоду он меряет флотом. Летящие флоты
     * считаются наравне со стоящими — они тоже сила империи, просто в пути.
     * <p>
     * Считается одним проходом: характеристики проектов берутся раз на игрока, а состав
     * всех его флотов — одной выборкой.
     */
    @Transactional(readOnly = true)
    public Integer empirePower(PlayerEntity player) {
        List<FleetEntity> fleets = fleetRepository.findAllByOwnerPlayerId(player.getId()).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .toList();
        if (fleets.isEmpty()) {
            return 0;
        }
        Combat combat = combat(player);
        Map<UUID, List<FleetShipEntity>> composition = composition(fleets);
        return fleets.stream()
                .mapToInt(fleet -> combat.power(
                        composition.getOrDefault(fleet.getId(), List.of()), fleet.getShips()))
                .sum();
    }

    /**
     * Сила флотов всех переданных империй — одной выборкой на партию (п. 11.1).
     * <p>
     * Конец хода спрашивает её у каждого игрока: и дипломатия ИИ, и летопись сравнивают
     * империи между собой. Запросом на игрока это восемь походов в базу за ход, и каждый
     * из них сбрасывал туда всё, что ход успел изменить. Флоты читаются разом, а
     * характеристики проектов поднимаются только у тех, у кого флот есть.
     */
    @Transactional(readOnly = true)
    public Map<UUID, Integer> empirePowerByPlayer(UUID gameId, List<PlayerEntity> players) {
        Map<UUID, List<FleetEntity>> byOwner = fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .collect(Collectors.groupingBy(FleetEntity::getOwnerPlayerId));

        // Проекты, их составы и состав флотов — ОДНОЙ выборкой на партию каждое (12.10.2026):
        // прежде боевой контекст собирался на каждую империю своими тремя запросами, и ещё один
        // уходил за составом её флотов. Изнутри посчитанного хода каждый запрос заставляет
        // Hibernate сбросить в базу накопленное, и на восьми империях этот замер мощи был
        // половиной фазы ИИ (32–43 мс из 80 на огромной галактике к сотому ходу).
        Map<UUID, ShipDesignEntity> designs = shipDesignService.designsOfGame(gameId);
        Map<UUID, List<ShipDesignRules.Item>> items = shipDesignService.itemsOf(designs.values());
        Map<UUID, List<FleetShipEntity>> composition = composition(
                byOwner.values().stream().flatMap(List::stream).toList());

        Map<UUID, Integer> power = new HashMap<>();
        for (PlayerEntity player : players) {
            List<FleetEntity> fleets = byOwner.getOrDefault(player.getId(), List.of());
            if (fleets.isEmpty()) {
                power.put(player.getId(), 0);
                continue;
            }
            Combat combat = combat(player, designs, items);
            power.put(player.getId(), fleets.stream()
                    .mapToInt(fleet -> combat.power(
                            composition.getOrDefault(fleet.getId(), List.of()), fleet.getShips()))
                    .sum());
        }
        return power;
    }

    /**
     * Очки исследований разведлабораторий по империям — п. 8, п. 9 (13.10.2026, перенос MOO II):
     * «generates RPs depending on the ship's size (RPs = 1, 2, 4, 8, 16, or 32)» — от фрегата до
     * Левиафана, удвоением на каждый корпус. Флоты, проекты и составы берутся одной выборкой на
     * партию: зовёт это фаза науки изнутри посчитанного хода. Лаборатория в полёте работает тоже.
     */
    public Map<UUID, Integer> scoutLabPoints(UUID gameId) {
        List<FleetEntity> fleets = fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .toList();
        if (fleets.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ShipDesignEntity> designs = shipDesignService.designsOfGame(gameId);
        Map<UUID, List<ShipDesignRules.Item>> items = shipDesignService.itemsOf(designs.values());
        Map<UUID, List<FleetShipEntity>> composition = composition(fleets);
        Map<UUID, Integer> points = new HashMap<>();
        for (FleetEntity fleet : fleets) {
            for (FleetShipEntity row : composition.getOrDefault(fleet.getId(), List.of())) {
                int labs = items.getOrDefault(row.getDesignId(), List.of()).stream()
                        .mapToInt(item -> item.component().amount(ShipEffectType.SCOUT_LAB) * item.count())
                        .sum();
                ShipDesignEntity design = designs.get(row.getDesignId());
                if (labs <= 0 || design == null) {
                    continue;
                }
                int hullClass = Math.min(6, Math.max(1, shipCatalog.hull(design.getHullCode()).sortOrder()));
                points.merge(fleet.getOwnerPlayerId(), labs * (1 << (hullClass - 1)) * row.getShips(), Integer::sum);
            }
        }
        return points;
    }

    /**
     * Боевой контекст из проектов, уже вычитанных на всю партию, — тот же, что
     * {@link #combat(PlayerEntity)}: все проекты игрока, и действующие, и вытесненные.
     */
    private Combat combat(PlayerEntity player, Map<UUID, ShipDesignEntity> designsOfGame,
                          Map<UUID, List<ShipDesignRules.Item>> itemsOfGame) {
        Map<UUID, ShipDesignEntity> designs = designsOfGame.values().stream()
                .filter(design -> player.getId().equals(design.getOwnerPlayerId()))
                .collect(Collectors.toMap(ShipDesignEntity::getId, design -> design));
        Map<UUID, List<ShipDesignRules.Item>> items = new HashMap<>(designs.size());
        for (UUID id : designs.keySet()) {
            // Проект без единой части в выборке отсутствует — так же, как у itemsOf игрока.
            if (itemsOfGame.containsKey(id)) {
                items.put(id, itemsOfGame.get(id));
            }
        }
        RaceEffects race = raceService.effects(player);
        return new Combat(shipDesignService.statsFromItems(designs.values(), items, race),
                designs, items, shipCatalog, shipDesignRules, race);
    }

    /**
     * Инициатива флота одним заходом — п. 8: сила и скорость сразу.
     * <p>
     * Заведено ради конца хода. Сила и скорость по отдельности строят боевой контекст
     * игрока КАЖДАЯ — а он это выборка всех проектов империи вместе с их составом и
     * прибавками офицеров, — и каждая же заново вычитывает состав флота. На инициативу,
     * которая спрашивается у всякого встреченного флота, уходило вдвое больше работы, чем
     * нужно. Выборка стеков на круге 7 показала `ShipDesignService` почти третью всего
     * хода, и это одно из мест, откуда он туда попадал.
     */
    @Transactional(readOnly = true)
    public Integer initiativeOf(FleetEntity fleet, PlayerEntity owner) {
        Combat combat = combat(owner);
        List<FleetShipEntity> rows = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId());
        return initiative(combat.power(rows, fleet.getShips()), combat.speed(rows));
    }

    /** Скорость флота игрока — по самому медленному кораблю. */
    @Transactional(readOnly = true)
    public Integer speed(FleetEntity fleet, PlayerEntity owner) {
        return combat(owner).speed(fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()));
    }

    /**
     * Сколько командных очков занимают флоты каждой империи — п. 8.
     * <p>
     * Одной выборкой на партию: это считается в конце хода, а выборка на игрока там
     * стоит целого хода. Летящие флоты считаются наравне со стоящими — корабль занимает
     * место в строю и в пути.
     */
    @Transactional(readOnly = true)
    public Map<UUID, Integer> commandUsedByPlayer(UUID gameId) {
        List<FleetEntity> fleets = fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .toList();
        if (fleets.isEmpty()) {
            return Map.of();
        }

        Map<UUID, ShipDesignEntity> designs = shipDesignService.designsOfGame(gameId);
        Map<UUID, List<FleetShipEntity>> composition = composition(fleets);

        Map<UUID, Integer> used = new HashMap<>();
        for (FleetEntity fleet : fleets) {
            int points = composition.getOrDefault(fleet.getId(), List.of()).stream()
                    .mapToInt(row -> {
                        ShipDesignEntity design = designs.get(row.getDesignId());
                        return design == null
                                ? 0
                                : shipCatalog.hull(design.getHullCode()).command() * row.getShips();
                    })
                    .sum();
            used.merge(fleet.getOwnerPlayerId(), points, Integer::sum);
        }
        return Map.copyOf(used);
    }

    /** Расовая прибавка к атаке кораблей — п. 7. */
    public Integer shipPower(PlayerEntity player) {
        return raceService.effects(player).shipAttackPercent();
    }

    /** Названия систем партии — для флотов и встреч. */
    public Map<UUID, String> systemNames(UUID gameId) {
        return starSystemRepository.findAllByGameIdWithPlanets(gameId).stream()
                .sorted(GameOrder.SYSTEMS)
                .collect(Collectors.toMap(StarSystemEntity::getId, StarSystemEntity::getName,
                        (first, second) -> first));
    }

    /**
     * Флоты партии по системам — нужны фазе встреч.
     * <p>
     * Летящие в выборку не попадают: флот в пути не стоит в системе вылета и встретиться
     * там ни с кем не может — п. 8.
     */
    public Map<UUID, List<FleetEntity>> bySystem(UUID gameId) {
        return fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .filter(fleet -> !Boolean.TRUE.equals(fleet.isInFlight()))
                .collect(Collectors.groupingBy(FleetEntity::getStarSystemId));
    }

    public FleetEntity require(UUID fleetId) {
        return fleetRepository.findById(fleetId)
                .orElseThrow(() -> new NotFoundException("fleet.notFound", fleetId));
    }

    /** Стоящий флот игрока в системе; пусто — флота там нет. Летящий не в счёт — п. 8. */
    public FleetEntity fleetAt(UUID playerId, UUID starSystemId) {
        return fleetRepository
                .findByOwnerPlayerIdAndStarSystemIdAndTargetSystemIdIsNull(playerId, starSystemId)
                .orElse(null);
    }

    /**
     * Куда флоты империи вообще могут долететь — п. 8.
     * <p>
     * Дальность даёт топливо, но меряется она не от цели до цели, а <b>от опорных точек
     * империи</b>: в MOO II флот летает внутри облака вокруг своих миров, и расширяют это
     * облако колонии, а не двигатели. Родная система считается всегда — с неё империя и
     * начинает, даже потеряв все колонии.
     * <p>
     * <b>Опоры — только свои миры.</b> Раньше опорой считалась и система, где просто
     * стоит свой флот: колонизировать чужие звёзды игра не умела, и по правилам оригинала
     * империя осталась бы запертой в пузыре вокруг родной звезды навсегда. Теперь есть
     * колониальный корабль (п. 4.1), пузырь растёт вместе с колониями, и стоянки флотов
     * из опор убраны — как в MOO II, где дальность даёт колония или застава, а не сам
     * факт, что корабль куда-то долетел.
     * <p>
     * Список уходит клиенту целиком: по нему на карте рисуется зелёная линия к достижимой
     * звезде и красная — к недостижимой, ещё до того, как приказ отдан.
     */
    @Transactional(readOnly = true)
    public Set<UUID> reachableSystems(GameEntity game, PlayerEntity player) {
        return reachableSystems(game, player, flightRules.rangeParsecs(technologies(player)));
    }

    /**
     * То же, но на заданную дальность — п. 8: у корабля с дополнительными баками она своя,
     * и карта рисует линию по его списку, а не по общему.
     */
    @Transactional(readOnly = true)
    public Set<UUID> reachableSystems(GameEntity game, PlayerEntity player, Integer rangeParsecs) {
        List<StarSystemEntity> systems = starSystemRepository
                .findAllByGameIdWithPlanets(game.getId()).stream()
                .sorted(GameOrder.SYSTEMS)
                .toList();
        double range = rangeParsecs;
        double squared = range * range;

        List<StarSystemEntity> bases = systems.stream()
                .filter(system -> owns(system, player.getId())
                        || system.getId().equals(player.getHomeSystemId()))
                .toList();
        if (bases.isEmpty()) {
            return Set.of();
        }

        return systems.stream()
                .filter(system -> bases.stream()
                        .anyMatch(base -> distanceSquared(base, system) <= squared))
                .map(StarSystemEntity::getId)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Дальность топлива империи в парсеках — её показывает шапка экрана флота.
     * <p>
     * Это дальность корабля БЕЗ дополнительных баков (п. 8): баки — модуль, и что даёт он,
     * видно у каждого флота своей строкой.
     */
    @Transactional(readOnly = true)
    public Integer rangeParsecs(PlayerEntity player) {
        return flightRules.rangeParsecs(technologies(player));
    }

    /**
     * Корабли, которые уходят по этому приказу, — п. 8: по ним меряются дальность строя.
     * Пустой приказ значит «весь флот», как и в самой отправке.
     */
    private List<FleetShipEntity> leaving(FleetEntity fleet, List<FleetShipOrder> order) {
        List<FleetShipEntity> rows = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId());
        if (order == null || order.isEmpty()) {
            return rows;
        }
        Set<UUID> designs = order.stream()
                .filter(one -> one.ships() != null && one.ships() > 0)
                .map(FleetShipOrder::designId)
                .collect(Collectors.toSet());
        return rows.stream().filter(row -> designs.contains(row.getDesignId())).toList();
    }

    /** Умеет ли империя менять курс флота в полёте — п. 8. */
    @Transactional(readOnly = true)
    public Boolean canRedirect(PlayerEntity player) {
        return flightRules.canRedirect(technologies(player));
    }

    /**
     * Проверка дальности перед отправкой: то же правило, что показывает линия на карте.
     * Клиент её рисует, но решает сервер — приказ мог прийти и мимо интерфейса.
     */
    private void requireInRange(GameEntity game, PlayerEntity player, StarSystemEntity target,
                                Set<String> technologies, Integer rangePercent) {
        Integer range = flightRules.rangeParsecs(technologies, rangePercent);
        if (reachableSystems(game, player, range).contains(target.getId())) {
            return;
        }
        throw new ConflictException("fleet.outOfRange", target.getName(), range);
    }

    /** Коды изученных игроком технологий: от них зависят и дальность, и смена курса. */
    private Set<String> technologies(PlayerEntity player) {
        return playerTechnologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(player.getId()).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .collect(Collectors.toSet());
    }

    /** Есть ли у игрока колония в этой системе: из таких и меряется дальность полёта. */
    /**
     * Отход из боя — п. 8 (06.10.2026, решение хозяина проекта): флот, все корабли которого
     * ушли с поля или погибли, летит к БЛИЖАЙШЕЙ своей колонии или заставе. Дальность не
     * спрашивается: цель — своя опора, а дальность и меряется от опор. Своих миров нет —
     * к родной звезде; нет и её — флот остаётся, где стоял.
     *
     * @return улетевший флот или {@code null}, если улетать некому или некуда
     */
    @Transactional
    public FleetEntity fallBack(PlayerEntity player, UUID fromSystemId) {
        FleetEntity fleet = fleetAt(player.getId(), fromSystemId);
        if (fleet == null || fleet.getShips() <= 0) {
            return null;
        }
        StarSystemEntity from = starSystemRepository.findById(fromSystemId).orElse(null);
        if (from == null) {
            return null;
        }
        GameEntity game = from.getGame();
        List<StarSystemEntity> systems = starSystemRepository.findAllByGameIdWithPlanets(game.getId()).stream()
                .filter(system -> !system.getId().equals(fromSystemId))
                .sorted(GameOrder.SYSTEMS)
                .toList();
        Comparator<StarSystemEntity> nearest = Comparator.comparingDouble(system ->
                flightRules.distanceParsecs(from.getXParsec(), from.getYParsec(),
                        system.getXParsec(), system.getYParsec()));
        StarSystemEntity target = systems.stream()
                .filter(system -> owns(system, player.getId()))
                .min(nearest)
                .orElseGet(() -> systems.stream()
                        .filter(system -> system.getId().equals(player.getHomeSystemId()))
                        .findFirst()
                        .orElse(null));
        if (target == null) {
            return null;
        }
        fleet.setAutoExplore(Boolean.FALSE);
        FleetEntity flying = depart(game, fleet, target, combat(player));
        log.info("Флот игрока {} отступил из боя к системе {}: в пути до хода {}",
                player.getName(), target.getName(), flying.getArrivalTurn());
        return flying;
    }

    /**
     * Радиус чужого варп-перехватчика в системе цели, парсеков; ноль — его нет (п. 8). Свой
     * перехватчик своих не держит. Выборка на запрос игрока, не изнутри хода: ИИ передаёт радиус
     * сам, по уже загруженным постройкам.
     */
    private Integer interdictor(StarSystemEntity target, UUID playerId) {
        List<UUID> foreign = target.getPlanets().stream()
                .filter(planet -> planet.getOwnerPlayerId() != null && !playerId.equals(planet.getOwnerPlayerId()))
                .map(com.sddnw.server.domain.entity.PlanetEntity::getId)
                .toList();
        if (foreign.isEmpty()) {
            return 0;
        }
        return planetBuildingRepository.findAllByPlanetIdIn(foreign).stream()
                .map(building -> buildingCatalog.byCode().get(building.getBuildingCode()))
                .filter(java.util.Objects::nonNull)
                .mapToInt(building -> building.amount(com.sddnw.server.domain.enums.BuildingEffectType.WARP_INTERDICTOR))
                .max()
                .orElse(0);
    }

    /**
     * Опыт уцелевшим кораблям флота за бой — п. 8 ({@link CrewRules#BATTLE_XP}). Флот, погибший
     * целиком, уже удалён — прибавлять некому.
     */
    @Transactional
    public void gainExperience(UUID fleetId, int xp) {
        if (fleetId == null) {
            return;
        }
        for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleetId)) {
            if (row.getShips() > 0) {
                row.setExperience(CrewRules.gained(row.getExperience(), xp));
                fleetShipRepository.save(row);
            }
        }
    }

    /**
     * Космическая академия учит стоящих — п. 8 (перенос MOO II): каждый ход флот, стоящий в системе,
     * где у хозяина есть академии, получает по очку опыта за каждую. Одной выборкой флотов и одной —
     * их состава на партию; академии считает тот, кто уже держит постройки хода.
     *
     * @param academies система → хозяин → сколько у него там академий
     */
    @Transactional
    public void trainAtAcademies(UUID gameId, Map<UUID, Map<UUID, Integer>> academies) {
        if (academies.isEmpty()) {
            return;
        }
        List<FleetEntity> stationed = fleetRepository.findAllByGameId(gameId).stream()
                .filter(fleet -> fleet.getTargetSystemId() == null && fleet.getShips() > 0)
                .filter(fleet -> academies.getOrDefault(fleet.getStarSystemId(), Map.of())
                        .getOrDefault(fleet.getOwnerPlayerId(), 0) > 0)
                .toList();
        if (stationed.isEmpty()) {
            return;
        }
        Map<UUID, List<FleetShipEntity>> rows = composition(stationed);
        for (FleetEntity fleet : stationed) {
            int xp = CrewRules.ACADEMY_XP_PER_TURN
                    * academies.get(fleet.getStarSystemId()).get(fleet.getOwnerPlayerId());
            for (FleetShipEntity row : rows.getOrDefault(fleet.getId(), List.of())) {
                row.setExperience(CrewRules.gained(row.getExperience(), xp));
                fleetShipRepository.save(row);
            }
        }
    }

    /** Населённая колония игрока в системе — у таких стоят врата (п. 8): застава их не держит. */
    private Boolean colonyIn(StarSystemEntity system, UUID playerId) {
        return system.getPlanets().stream()
                .anyMatch(planet -> playerId.equals(planet.getOwnerPlayerId()) && planet.getPopulation() > 0);
    }

    private Set<String> technologies(UUID playerId) {
        return playerTechnologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(playerId).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .collect(Collectors.toSet());
    }

    private Boolean owns(StarSystemEntity system, UUID playerId) {
        return system.getPlanets().stream()
                .anyMatch(planet -> playerId.equals(planet.getOwnerPlayerId()));
    }

    /** Квадрат расстояния в парсеках: корень для сравнения с дальностью не нужен. */
    private double distanceSquared(StarSystemEntity first, StarSystemEntity second) {
        double dx = first.getXParsec() - second.getXParsec();
        double dy = first.getYParsec() - second.getYParsec();
        return dx * dx + dy * dy;
    }

    /**
     * Потери боя: корабли списываются, пустой флот исчезает — п. 8.
     * <p>
     * Списываются слабейшие корабли первыми. Реконструкция: настоящего боя MOO II в игре
     * ещё нет (см. {@code stub/SpaceBattleService}), а какие именно корабли погибли,
     * теперь спрашивается — состав флота стал известен. Слабейший гибнет первым потому,
     * что он и держит меньше всех; когда появится тактическая сцена, потери придут из неё.
     */
    @Transactional
    public void applyLosses(FleetEntity fleet, Integer losses, PlayerEntity owner) {
        if (fleet == null || losses <= 0) {
            return;
        }
        // Лидер флота может погибнуть вместе со своим кораблём (п. 6) — решается до списания.
        if (casualties != null) {
            casualties.afterLosses(fleet, fleet.getShips(), Math.min(losses, fleet.getShips()),
                    owner == null ? null : owner.getSlot());
        }
        fleet.setShips(Math.max(0, fleet.getShips() - losses));
        if (fleet.getShips() == 0) {
            fleetShipRepository.deleteAllByFleetId(fleet.getId());
            fleetRepository.delete(fleet);
            return;
        }
        fleetRepository.save(fleet);

        // Владельца может уже не быть в партии — тогда все корабли равны, и порядок
        // списания не важен.
        Combat combat = owner == null
                ? new Combat(Map.of(), Map.of(), Map.of(), shipCatalog, shipDesignRules, RaceEffects.NONE)
                : combat(owner);
        // Потери списываются со слабейших, а спор равных решает порядок ПРОЕКТОВ: сортировка
        // устойчива, и без второго ключа равные строки сохраняли бы порядок выборки — то есть
        // порядок случайных UUID (см. GameOrder.fleetShips).
        List<FleetShipEntity> rows = new ArrayList<>(fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId()));
        rows.sort(Comparator.comparing((FleetShipEntity row) -> combat.shipPower(row.getDesignId()))
                .thenComparing(GameOrder.fleetShips(combat.designs())));

        int left = losses;
        for (FleetShipEntity row : rows) {
            if (left <= 0) {
                break;
            }
            int killed = Math.min(left, row.getShips());
            left -= killed;
            row.lose(killed);
            if (row.getShips() == 0) {
                fleetShipRepository.delete(row);
            } else {
                fleetShipRepository.save(row);
            }
        }
    }

    /**
     * Потери тактического боя — п. 8: погибшие корабли списываются поимённо, по проектам.
     * <p>
     * В отличие от {@link #applyLosses}, гадать, кто именно погиб, не нужно: бой считал
     * корабли по одному и знает, какого проекта каждый. Пустой флот исчезает — уводить
     * с поля некого.
     */
    @Transactional
    public void applyBattleLosses(FleetEntity fleet, Map<UUID, Integer> lostByDesign) {
        if (fleet == null || lostByDesign.isEmpty()) {
            return;
        }

        int lost = 0;
        for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId())) {
            Integer killed = lostByDesign.get(row.getDesignId());
            if (killed == null || killed <= 0) {
                continue;
            }
            int actual = Math.min(killed, row.getShips());
            lost += actual;
            row.lose(actual);
            if (row.getShips() == 0) {
                fleetShipRepository.delete(row);
            } else {
                fleetShipRepository.save(row);
            }
        }

        // Лидер флота может погибнуть вместе со своим кораблём (п. 6).
        if (casualties != null && lost > 0) {
            casualties.afterLosses(fleet, fleet.getShips(), Math.min(lost, fleet.getShips()), null);
        }
        fleet.setShips(Math.max(0, fleet.getShips() - lost));
        if (fleet.getShips() == 0) {
            fleetShipRepository.deleteAllByFleetId(fleet.getId());
            fleetRepository.delete(fleet);
            return;
        }
        fleetRepository.save(fleet);
    }

    /**
     * Гибель корабельных лидеров в бою — п. 6. Полем, а не параметром конструктора: службу флотов
     * собирают руками юнит-тесты, а им лидеры ни к чему.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LeaderCasualtyService casualties;

    /**
     * Уносит из флота слабейший корабль — п. 11: так считается потеря на минном поле.
     * <p>
     * Слабейший, а не первый попавшийся: мины бьют по броне и внутренностям, и первым
     * разваливается тот, у кого их меньше. При равной броне слабейшим считается тот, кто
     * меньше стреляет, — среди одинаково защищённых кораблей это и есть более слабый.
     * <p>
     * <b>Спор равных решает порядок проектов, а не идентификатор строки.</b> Прежде здесь
     * стояло {@code thenComparing(FleetShipEntity::getId)} с припиской «выбор определён до
     * последнего числа» — а идентификатор строки это случайный UUID, выданный Hibernate при
     * записи, и во втором прогоне той же партии он другой. Равные строки тут не редкость, а
     * правило: один корпус держит один проект, а проектов в ячейке со временем два —
     * заведённый вначале и вытеснивший его после новой пушки (п. 8). Броня у них общая,
     * пушки разные, и жребий решал, какой из двух линкоров съест амёба. Измерено 25.09.2026
     * — см. {@link GameOrder#fleetShips}.
     *
     * @return сколько кораблей потеряно: ноль — флот пуст или во флоте нечего терять
     */
    private Integer loseWeakest(FleetEntity fleet, Map<UUID, ShipStats> stats,
                                Map<UUID, ShipDesignEntity> designs) {
        FleetShipEntity weakest = fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId())
                .stream()
                .filter(row -> row.getShips() > 0)
                .min(Comparator
                        .comparing((FleetShipEntity row) -> {
                            ShipStats value = stats.get(row.getDesignId());
                            return value == null ? 0 : value.structure() + value.armour();
                        })
                        .thenComparing(row -> {
                            ShipStats value = stats.get(row.getDesignId());
                            return value == null ? 0 : value.attack();
                        })
                        .thenComparing(GameOrder.fleetShips(designs)))
                .orElse(null);
        if (weakest == null) {
            return 0;
        }
        applyBattleLosses(fleet, Map.of(weakest.getDesignId(), 1));
        return 1;
    }

    /**
     * ОРБИТА ЗА ВРАГОМ — десант не садится (19.10.2026, журнал задач, пункт 40, решение хозяина проекта): в системе
     * стоит флот с боевыми кораблями империи, с которой у высаживающегося война. Так и в оригинале: транспорт садится,
     * лишь выиграв бой в системе, — а у нас он садился мимо чужого флота, и флот, державший орбиту взятой колонии, не
     * значил ничего (прежний хозяин отбивал половину захватов за 4–12 ходов). Правило одно на человека и ИИ.
     */
    @Transactional(readOnly = true)
    public Boolean orbitHeldAgainst(UUID invaderId, UUID systemId) {
        Map<UUID, ShipDesignEntity> designs = null;
        for (FleetEntity fleet : fleetRepository.findAllByStarSystemIdAndTargetSystemIdIsNull(systemId)) {
            if (fleet.getOwnerPlayerId().equals(invaderId) || fleet.getShips() <= 0
                    || !Boolean.TRUE.equals(diplomacyService.atWar(invaderId, fleet.getOwnerPlayerId()))) {
                continue;
            }
            if (designs == null) {
                designs = shipDesignService.designsOfGame(fleet.getGameId());
            }
            for (FleetShipEntity row : fleetShipRepository.findAllByFleetIdOrderByIdAsc(fleet.getId())) {
                ShipDesignEntity design = designs.get(row.getDesignId());
                if (row.getShips() > 0 && design != null && design.getRole() == ShipRole.WARSHIP) {
                    return Boolean.TRUE;
                }
            }
        }
        return Boolean.FALSE;
    }

    /**
     * Держит ли договор руки связанными — п. 15: та же проверка, что у нападения.
     * <p>
     * Минное поле своих и союзников не трогает: сеть ставят вокруг СВОЕЙ системы, и рвать
     * ею договор было бы нападением без объявления.
     */
    private Boolean peaceBound(UUID visitor, UUID owner) {
        try {
            diplomacyService.requireAttackAllowed(owner, visitor);
            return Boolean.FALSE;
        } catch (ConflictException forbidden) {
            return Boolean.TRUE;
        }
    }

    /** Игроки партии по идентификатору — общая мелочь для встреч и отчётов. */
    public Map<UUID, PlayerEntity> playersById(List<PlayerEntity> players) {
        return players.stream().collect(Collectors.toMap(PlayerEntity::getId, Function.identity()));
    }
}
