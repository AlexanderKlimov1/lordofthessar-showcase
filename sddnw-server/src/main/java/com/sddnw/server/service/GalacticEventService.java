package com.sddnw.server.service;

import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.entity.DiplomacyRelationEntity;
import com.sddnw.server.domain.entity.FleetEntity;
import com.sddnw.server.domain.entity.FleetShipEntity;
import com.sddnw.server.domain.entity.PlanetBuildingEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.ShipDesignEntity;
import com.sddnw.server.domain.enums.GalacticEvent;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.SpaceMonster;
import com.sddnw.server.dto.AcquiredTechnologyDto;
import com.sddnw.server.repository.DiplomacyRelationRepository;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.FleetShipRepository;
import com.sddnw.server.repository.PlanetBuildingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Случайные галактические события — п. 11.1, события MOO II.
 * <p>
 * «Время от времени случаются удачи, беды и напасти, к которым игрок не причастен», и в
 * окне новой игры их можно выключить — здесь так же: партия помнит свой выбор
 * ({@code game.galacticEvents}), и выключенные события не случаются вовсе.
 * <p>
 * <b>Кому достанется — правило оригинала:</b> «дурные события чаще случаются с ведущими
 * империями, а добрые — с теми, кто отстал». Кто ведёт, а кто отстал, считается той же
 * мощью, что рисует график окна «Инфо» и по которой сравнивают себя империи ИИ
 * ({@link EmpireMightRules}): одна мера на всю игру. Жребий взвешенный, а не выбор
 * первого: отставший не застрахован от беды, просто она реже приходит к нему.
 * <p>
 * <b>Раса «Везучие»</b> (п. 7): к ней дурные события не приходят вовсе, а добрые приходят
 * вдвое чаще — в MOO II это и есть смысл этой стороны расы.
 * <p>
 * <b>Событие обязано быть замеченным.</b> Каждое пишется в отчёт хода тому, кого касается
 * (код {@code GALACTIC}), и попадает в диалог итогов хода: событие, которого игрок не
 * увидел, для игры не случилось. Поэтому событие, которому не на что упасть (нет колоний,
 * нет флота в пути, не с кем ссорить), не выбирается — вместо него берётся другое.
 */
@Service
public class GalacticEventService {

    private static final Logger log = LoggerFactory.getLogger(GalacticEventService.class);

    /**
     * Как часто в партии что-то случается, в процентах на ход.
     * <p>
     * <i>Реконструкция:</i> частоту MOO II не публикует. Восемь процентов — это событие
     * раз в дюжину ходов на всю галактику: партия живёт своей жизнью, но новости не
     * заслоняют игру.
     */
    private static final int EVENT_CHANCE_PERCENT = 8;

    /** Во сколько раз ведущая империя вероятнее получит беду, а отстающая — удачу. */
    public static final int STANDING_BIAS = 3;

    /** Насколько чаще добрые события приходят к везучей расе. */
    private static final int LUCKY_BONUS = 2;

    /** Сколько денег приносит пожертвование и сколько уносят пираты, в процентах казны. */
    private static final int DONATION_PERCENT = 25;
    private static final int PIRATES_PERCENT = 20;
    private static final int DONATION_MIN = 50;

    /** Насколько землетрясение убавляет население колонии, в процентах. */
    private static final int EARTHQUAKE_PERCENT = 25;

    /** На сколько династический брак и убийство двигают доверие. */
    private static final int MARRIAGE_TRUST = 20;
    private static final int ASSASSIN_TRUST = 20;

    /** На сколько ходов воронка искривления отбрасывает летящий флот. */
    private static final int WARP_FUNNEL_TURNS = 3;

    private final EmpireInfoService empireInfoService;
    private final ResearchService researchService;
    private final RaceService raceService;
    private final PlanetBuildingRepository buildingRepository;
    private final FleetRepository fleetRepository;
    private final FleetShipRepository fleetShipRepository;
    private final DiplomacyRelationRepository relationRepository;
    private final ShipDesignService shipDesignService;
    private final PopulationCalculator populationCalculator;
    private final Messages messages;
    private final EmpireActivityService activity;
    private final com.sddnw.server.repository.GalacticEffectRepository effectRepository;
    private final GalacticEffects effects;
    private final FleetService fleetService;

    /** Сколько ходов длятся события с памятью (22.10.2026, перенос MOO II) — реконструкция: оригинал чисел не называет. */
    static final int PLAGUE_TURNS = 8;
    static final int BOOM_TURNS = 10;
    static final int COMET_TURNS = 10;
    static final int FLUX_TURNS = 5;
    static final int SUPERNOVA_TURNS = 15;
    static final int ANOMALY_TURNS = 5;
    static final int BEAST_TURNS = 10;
    static final int EEL_TURNS = 5;

    /**
     * Сколько ходов чудище налёта летит к колонии (журнал, пункт 45). <i>Реконструкция:</i> в оригинале бродячее
     * чудище идёт по карте; у нас по карте оно не ходит, а объявляется с отсчётом, как комета, — три хода хватает,
     * чтобы привести к колонии флот.
     */
    static final int RAID_APPROACH_TURNS = 3;

    /** Откуп от дракона в золоте — 500 BC оригинала (журнал, пункт 45). */
    public static final int DRAGON_BRIBE = 500;

    /** Шанс варп-зверя за ход сожрать корабль империи в полёте, в процентах. */
    static final int BEAST_BITE_PERCENT = 30;

    private final com.sddnw.server.repository.PlayerRepository playerRepository;

    public GalacticEventService(EmpireInfoService empireInfoService,
                                ResearchService researchService,
                                RaceService raceService,
                                PlanetBuildingRepository buildingRepository,
                                FleetRepository fleetRepository,
                                FleetShipRepository fleetShipRepository,
                                DiplomacyRelationRepository relationRepository,
                                ShipDesignService shipDesignService,
                                PopulationCalculator populationCalculator,
                                Messages messages,
                                EmpireActivityService activity,
                                com.sddnw.server.repository.GalacticEffectRepository effectRepository,
                                GalacticEffects effects,
                                FleetService fleetService,
                                com.sddnw.server.repository.PlayerRepository playerRepository) {
        this.playerRepository = playerRepository;
        this.activity = activity;
        this.effectRepository = effectRepository;
        this.effects = effects;
        this.fleetService = fleetService;
        this.empireInfoService = empireInfoService;
        this.researchService = researchService;
        this.raceService = raceService;
        this.buildingRepository = buildingRepository;
        this.fleetRepository = fleetRepository;
        this.fleetShipRepository = fleetShipRepository;
        this.relationRepository = relationRepository;
        this.shipDesignService = shipDesignService;
        this.populationCalculator = populationCalculator;
        this.messages = messages;
    }

    /**
     * Смена климата колонии событием — п. 4.1, п. 11.1. Вместимость планеты записана на ней
     * самой и выведена из климата при рождении галактики, поэтому меняется ВМЕСТЕ с ним: без
     * этого сдвиг оси (климат становится земным) у терпимой расы РЕЗАЛ вместимость — её
     * расовая прибавка на суровом климате велика, на земном равна нулю, а записанная часть
     * оставалась от бедного климата. Замер партии ИИ: Литари, Canopus III, 4 жителя при
     * вместимости 1. Население, которому больше негде жить, уходит сразу, а не следующим
     * ходом: событие и есть то, что его выселило.
     */
    private void changeClimate(TurnContext context, PlanetEntity colony, PlanetClimate climate) {
        colony.setMaxPopulation(populationCalculator.reclimated(colony.getMaxPopulation(), colony.getPlanetSize(),
                colony.getClimate(), climate));
        colony.setClimate(climate);
        ColonyService.ColonyContext colonies = context.colonyContext();
        int capacity = colony.getMaxPopulation()
                + populationCalculator.raceCapacityBonus(colony.getPlanetSize(), climate, colonies.race(colony))
                + colonies.effects(colony).maxPopulationBonus();
        int capacityK = Math.max(1, capacity) * PlanetEntity.POPULATION_UNIT;
        if (colony.getPopulationK() > capacityK) {
            colony.setPopulationK(capacityK);
        }
    }

    /** Ход галактических событий: не чаще одного за ход и не в каждой партии — п. 11.1. */
    @Transactional
    public void apply(TurnContext context) {
        if (!Boolean.TRUE.equals(context.game().getGalacticEvents())) {
            return;
        }

        // События, которые длятся, идут своим ходом раньше нового жребия — своим жребием, чтобы новый
        // остался тем же, что и прежде.
        lasting(context, new Random(context.game().getSeed() * 97L + context.turn() * 101L));

        // Жребий от зерна партии и хода: перезагруженное сохранение считается так же.
        Random random = new Random(context.game().getSeed() * 53L + context.turn() * 59L);
        if (random.nextInt(100) >= EVENT_CHANCE_PERCENT) {
            return;
        }

        Map<UUID, Integer> might = empireInfoService.mightByPlayer(context);
        // Гостевая партия — удача вдвое чаще беды (пункт 36); обычная — пополам, тем же броском,
        // что и прежде, чтобы её партии повторялись по-старому.
        Boolean good = Boolean.TRUE.equals(context.game().getRichStart())
                ? random.nextInt(100) < GuestGameRules.GOOD_EVENT_PERCENT
                : random.nextBoolean();
        PlayerEntity target = pick(context, might, good, random);
        if (target == null) {
            return;
        }

        // Событий у знака несколько; берём подходящее — то, которому есть на что упасть.
        List<GalacticEvent> candidates = new ArrayList<>(
                java.util.Arrays.stream(GalacticEvent.values())
                        .filter(event -> event.getGood().equals(good))
                        // Блокада угря — след налёта, а не событие жребия (вес ноль).
                        .filter(event -> event.getWeight() > 0)
                        .toList());
        while (!candidates.isEmpty()) {
            GalacticEvent event = weighted(candidates, random);
            MessageKey story = happen(context, target, event, random);
            if (story != null) {
                context.report().add(target.getId(), "GALACTIC", story);
                // Замер бед и удач (пункт 36): сколько каждой империи досталось за партию.
                activity.record(context.game().getId(), target.getId(),
                        Boolean.TRUE.equals(good) ? EmpireActivityService.EVENT_GOOD : EmpireActivityService.EVENT_BAD);
                log.info("Галактическое событие {} у игрока {}: {}",
                        event.name(), target.getName(), story.key());
                return;
            }
            candidates.remove(event);
        }
    }

    /**
     * Кому достанется событие — п. 11.1, правило MOO II.
     * <p>
     * Дурное тянется к ведущему, доброе — к отстающему, но жребий взвешенный: у первого в
     * галактике втрое больше шансов на беду, чем у последнего, а не полная неизбежность.
     * Везучая раса (п. 7) в списке бед не участвует вовсе, а в списке удач весит вдвое.
     * <p>
     * <b>Становление неприкосновенно</b> (22.10.2026, решение хозяина проекта, на любой сложности): пока у империи
     * не построены и автоматизированная фабрика, и исследовательская лаборатория ({@link #established}), беды её
     * не находят. Вирус, укравший 126 очков и обнуливший первое исследование, для старта — катастрофа, а не
     * испытание. Начатые раньше беды (чума, комета) идут своим чередом.
     */
    private PlayerEntity pick(TurnContext context, Map<UUID, Integer> might, Boolean good,
                              Random random) {
        List<PlayerEntity> players = context.players().stream()
                .filter(player -> eligible(good, raceService.effects(player).lucky(),
                        Boolean.TRUE.equals(good) || established(context, player)))
                .toList();
        if (players.isEmpty()) {
            return null;
        }

        List<PlayerEntity> ranked = players.stream()
                .sorted(Comparator.comparingInt(player -> might.getOrDefault(player.getId(), 0)))
                .toList();

        List<Integer> weights = new ArrayList<>(ranked.size());
        for (int i = 0; i < ranked.size(); i++) {
            // Ранг от слабого к сильному: беде вес растёт к сильным, удаче — к слабым.
            int rank = Boolean.TRUE.equals(good) ? ranked.size() - 1 - i : i;
            int weight = standingWeight(rank, ranked.size());
            if (Boolean.TRUE.equals(good)
                    && Boolean.TRUE.equals(raceService.effects(ranked.get(i)).lucky())) {
                weight *= LUCKY_BONUS;
            }
            weights.add(weight);
        }

        int total = weights.stream().mapToInt(Integer::intValue).sum();
        int roll = random.nextInt(total);
        log.debug("Жребий события ({}): {}", Boolean.TRUE.equals(good) ? "доброе" : "дурное",
                java.util.stream.IntStream.range(0, ranked.size())
                        .mapToObj(i -> ranked.get(i).getName() + "=" + weights.get(i))
                        .toList());
        for (int i = 0; i < ranked.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) {
                return ranked.get(i);
            }
        }
        return ranked.get(ranked.size() - 1);
    }

    /**
     * Вес империи в жребии события по её месту: от единицы у последнего до
     * {@link #STANDING_BIAS} у первого, ровной лестницей — при ЛЮБОМ числе империй.
     * <p>
     * Прежде вес был {@code 1 + место * (STANDING_BIAS - 1)}, то есть росла каждая ступень, а
     * не вся лестница: при четырёх империях первый весил 7 против 1, при восьми — 15 против
     * 1, хотя обещано было «втрое». Лидер получал 44 % всех бед на четверых — перекос, который
     * сильный игрок замечает и читает как наказание за хорошую игру (backlog-promo, пункт 7;
     * решение хозяина проекта 02.10.2026 — ровно втрое, как в духе оригинала). Теперь на
     * четверых это 37,5 % против равной доли в 25 %.
     * <p>
     * Считается в целых: каждая ступень умножена на {@code размер - 1}, иначе дробный вес
     * пришлось бы округлять, и соседние места на малой лестнице слипались бы.
     *
     * @param rank место от 0 (наименее вероятный) до {@code size - 1} (наиболее)
     * @param size сколько империй в жребии
     */
    /**
     * Может ли событие выпасть империи — п. 7, п. 11.1: удача — любой; беда — только не везучей расе (её беды не
     * находят вовсе, будь она хоть первой в галактике: отсев идёт ДО раскладки по силе) и только вставшей на ноги.
     */
    static boolean eligible(Boolean good, Boolean lucky, boolean established) {
        return Boolean.TRUE.equals(good) || (!Boolean.TRUE.equals(lucky) && established);
    }

    /** Здания, без которых империя ещё встаёт на ноги и бед не получает ({@link #pick}). */
    static final java.util.Set<String> ESTABLISHED_BUILDINGS = java.util.Set.of("automated-factory", "research-laboratory");

    /** Построены ли у империи и автоматизированная фабрика, и исследовательская лаборатория — хоть где-нибудь. */
    private boolean established(TurnContext context, PlayerEntity player) {
        java.util.Set<String> built = new java.util.HashSet<>();
        for (PlanetEntity colony : context.coloniesOf(player.getId())) {
            context.colonyContext().buildings(colony).forEach(building -> built.add(building.code()));
        }
        return built.containsAll(ESTABLISHED_BUILDINGS);
    }

    static int standingWeight(int rank, int size) {
        if (size <= 1) {
            return 1;
        }
        return (size - 1) + rank * (STANDING_BIAS - 1);
    }

    /** Событие из списка по весам: у частых он больше. */
    private GalacticEvent weighted(List<GalacticEvent> events, Random random) {
        int total = events.stream().mapToInt(GalacticEvent::getWeight).sum();
        int roll = random.nextInt(total);
        for (GalacticEvent event : events) {
            roll -= event.getWeight();
            if (roll < 0) {
                return event;
            }
        }
        return events.get(events.size() - 1);
    }

    /**
     * Само событие: что оно делает и что об этом сказать игроку.
     *
     * @return рассказ для отчёта хода ключом с подстановками (п. 3.5): язык читателя
     *         внутри хода неизвестен; {@code null} — событию не на что упасть, и его
     *         место займёт другое
     */
    private MessageKey happen(TurnContext context, PlayerEntity player, GalacticEvent event,
                              Random random) {
        List<PlanetEntity> colonies = context.coloniesOf(player.getId());
        return switch (event) {
            case ANCIENT_SHIP -> gift(player, context.turn(), random, Boolean.FALSE, event);
            case SECRET_EXPERIMENT -> gift(player, context.turn(), random, Boolean.TRUE, event);

            case AXIS_SHIFT -> {
                PlanetEntity colony = worstClimate(colonies);
                if (colony == null || colony.getClimate() == PlanetClimate.TERRAN
                        || colony.getClimate() == PlanetClimate.GAIA) {
                    yield null;
                }
                changeClimate(context, colony, PlanetClimate.TERRAN);
                yield new MessageKey("turn.galactic.axisShift", event, colony.getName());
            }

            case MINERAL_DEPOSIT -> {
                PlanetEntity colony = any(colonies, random);
                MineralRichness richer = shift(colony == null ? null : colony.getMinerals(), 1);
                if (richer == null) {
                    yield null;
                }
                colony.setMinerals(richer);
                yield new MessageKey("turn.galactic.mineralDeposit",
                        event, colony.getName(), richer);
            }

            case DONATION -> {
                int amount = Math.max(DONATION_MIN, player.getCredits() * DONATION_PERCENT / 100);
                player.setCredits(player.getCredits() + amount);
                yield new MessageKey("turn.galactic.donation", event, amount);
            }

            case DIPLOMATIC_MARRIAGE -> trust(context, player, MARRIAGE_TRUST, event);
            case DIPLOMATIC_ASSASSIN -> trust(context, player, -ASSASSIN_TRUST, event);

            case WORMHOLE -> {
                FleetEntity fleet = travelling(context, player, random);
                if (fleet == null) {
                    yield null;
                }
                fleet.setArrivalTurn(context.turn() + 1);
                yield new MessageKey("turn.galactic.wormhole", event,
                        systemName(context, fleet.getTargetSystemId()));
            }

            case WARP_FUNNEL -> {
                FleetEntity fleet = travelling(context, player, random);
                if (fleet == null) {
                    yield null;
                }
                fleet.setArrivalTurn(fleet.getArrivalTurn() + WARP_FUNNEL_TURNS);
                yield new MessageKey("turn.galactic.warpFunnelTo", event,
                        systemName(context, fleet.getTargetSystemId()), WARP_FUNNEL_TURNS);
            }

            case COMPUTER_VIRUS -> {
                if (player.getResearchOptionCode() == null || player.getResearchPoints() <= 0) {
                    yield null;
                }
                Integer lost = player.getResearchPoints();
                player.setResearchPoints(0);
                yield new MessageKey("turn.galactic.computerVirus", event, lost);
            }

            case PIRATES -> {
                int stolen = player.getCredits() * PIRATES_PERCENT / 100;
                if (stolen <= 0) {
                    yield null;
                }
                player.setCredits(player.getCredits() - stolen);
                yield new MessageKey("turn.galactic.piratesShare", event, stolen, PIRATES_PERCENT);
            }

            case EARTHQUAKE -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || colony.getPopulation() <= 1) {
                    yield null;
                }
                int lost = Math.max(1, colony.getPopulation() * EARTHQUAKE_PERCENT / 100);
                colony.setPopulation(colony.getPopulation() - lost);
                String ruined = ruin(colony, random);
                yield ruined == null
                        ? new MessageKey("turn.galactic.earthquake", event, colony.getName(), lost)
                        : new MessageKey("turn.galactic.earthquakeRuined",
                                event, colony.getName(), lost, CatalogTexts.building(ruined));
            }

            case INDUSTRIAL_ACCIDENT -> {
                PlanetEntity colony = any(colonies, random);
                PlanetClimate worse = worsen(colony == null ? null : colony.getClimate());
                if (worse == null) {
                    yield null;
                }
                changeClimate(context, colony, worse);
                yield new MessageKey("turn.galactic.industrialAccident",
                        event, colony.getName(), worse);
            }

            case MINERAL_DEPLETION -> {
                PlanetEntity colony = any(colonies, random);
                MineralRichness poorer = shift(colony == null ? null : colony.getMinerals(), -1);
                if (poorer == null) {
                    yield null;
                }
                colony.setMinerals(poorer);
                yield new MessageKey("turn.galactic.mineralDepletion",
                        event, colony.getName(), poorer);
            }

            case EXPLODED_SHIP -> {
                FleetEntity fleet = anyFleet(context, player, random);
                if (fleet == null) {
                    yield null;
                }
                yield destroyShip(context, fleet, event, random);
            }

            case POPULATION_BOOM -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || lastingOn(context, colony.getId())) {
                    yield null;
                }
                start(context, event, player, colony, BOOM_TURNS);
                yield new MessageKey("turn.galactic.boom", event, colony.getName(), BOOM_TURNS);
            }

            case PLAGUE -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || colony.getPopulation() <= 2 || lastingOn(context, colony.getId())) {
                    yield null;
                }
                start(context, event, player, colony, PLAGUE_TURNS);
                yield new MessageKey("turn.galactic.plague", event, colony.getName(), PLAGUE_TURNS);
            }

            case COMET -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || lastingOn(context, colony.getId())) {
                    yield null;
                }
                start(context, event, player, colony, COMET_TURNS);
                yield new MessageKey("turn.galactic.comet", event, colony.getName(), COMET_TURNS);
            }

            case SUPERNOVA -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || Boolean.TRUE.equals(colony.getHomeworld())
                        || systemLasting(context, colony.getStarSystem().getId())) {
                    yield null;
                }
                start(context, event, player, colony, SUPERNOVA_TURNS);
                yield new MessageKey("turn.galactic.supernova", event, colony.getStarSystem().getName(), SUPERNOVA_TURNS);
            }

            case SPACETIME_ANOMALY -> {
                PlanetEntity colony = any(colonies, random);
                if (colony == null || systemLasting(context, colony.getStarSystem().getId())) {
                    yield null;
                }
                start(context, event, player, colony, ANOMALY_TURNS);
                yield new MessageKey("turn.galactic.anomaly", event, colony.getStarSystem().getName(), ANOMALY_TURNS);
            }

            case HYPERSPACE_FLUX -> {
                if (effects.active(context).stream().anyMatch(one -> one.getKind() == GalacticEvent.HYPERSPACE_FLUX)) {
                    yield null;
                }
                // Шторм — на всю галактику (MOO II: «preventing all ships from moving»): летящие задерживаются,
                // новые вылеты ждут, пока он стихнет; новость — всем империям.
                start(context, event, null, null, FLUX_TURNS);
                fleetRepository.findAllByGameId(context.game().getId()).stream()
                        .filter(fleet -> fleet.getTargetSystemId() != null && fleet.getArrivalTurn() != null)
                        .forEach(fleet -> fleet.setArrivalTurn(fleet.getArrivalTurn() + FLUX_TURNS));
                effects.forget(context.game().getId());
                for (PlayerEntity other : context.players()) {
                    if (!other.getId().equals(player.getId())) {
                        context.report().add(other.getId(), "GALACTIC",
                                new MessageKey("turn.galactic.flux", event, FLUX_TURNS));
                    }
                }
                yield new MessageKey("turn.galactic.flux", event, FLUX_TURNS);
            }

            case WARP_BEAST -> {
                if (effects.active(context).stream().anyMatch(one -> one.getKind() == GalacticEvent.WARP_BEAST
                        && player.getId().equals(one.getPlayerId()))) {
                    yield null;
                }
                start(context, event, player, null, BEAST_TURNS);
                yield new MessageKey("turn.galactic.beast", event, BEAST_TURNS);
            }

            case MONSTER_RAID -> raid(context, player, colonies, event, random);

            case EEL_BLOCKADE -> null;
        };
    }

    // ---------------------------------------------------------------------------------------------------------
    // События, которые длятся — 22.10.2026, перенос MOO II (EVENTMSE.LBX). Память — GalacticEffectEntity.
    // ---------------------------------------------------------------------------------------------------------

    /** Заводит действующее событие: цель — империя, колония (и её система) или вся галактика. */
    private void start(TurnContext context, GalacticEvent kind, PlayerEntity player, PlanetEntity colony, int turns) {
        com.sddnw.server.domain.entity.GalacticEffectEntity effect = new com.sddnw.server.domain.entity.GalacticEffectEntity();
        effect.setGameId(context.game().getId());
        effect.setKind(kind);
        effect.setPlayerId(player == null ? null : player.getId());
        effect.setPlanetId(colony == null ? null : colony.getId());
        effect.setStarSystemId(colony == null ? null : colony.getStarSystem().getId());
        effect.setStartTurn(context.turn());
        effect.setEndTurn(context.turn() + turns);
        effectRepository.save(effect);
        effects.active(context).add(effect);
    }

    /** На колонии уже идёт событие с памятью — второе на неё не ложится. */
    private boolean lastingOn(TurnContext context, UUID planetId) {
        return effects.active(context).stream().anyMatch(one -> planetId.equals(one.getPlanetId()));
    }

    /** В системе уже идёт событие на всю систему — сверхновая, аномалия или блокада. */
    private boolean systemLasting(TurnContext context, UUID systemId) {
        return effects.active(context).stream().anyMatch(one -> systemId.equals(one.getStarSystemId())
                && (one.getKind() == GalacticEvent.SUPERNOVA || one.getKind() == GalacticEvent.SPACETIME_ANOMALY
                || one.getKind() == GalacticEvent.EEL_BLOCKADE));
    }

    /**
     * Ход действующих событий: чума уносит жителей через ход, варп-зверь охотится на корабли в полёте, а на
     * последнем ходу событие срабатывает (комета, сверхновая) или кончается — и об этом говорится хозяину.
     */
    private void lasting(TurnContext context, Random random) {
        List<com.sddnw.server.domain.entity.GalacticEffectEntity> running = new ArrayList<>(effects.active(context));
        Map<UUID, PlanetEntity> colonies = context.colonies().stream()
                .collect(Collectors.toMap(PlanetEntity::getId, planet -> planet, (a, b) -> a));
        Map<UUID, PlayerEntity> players = context.players().stream()
                .collect(Collectors.toMap(PlayerEntity::getId, player -> player, (a, b) -> a));
        for (com.sddnw.server.domain.entity.GalacticEffectEntity effect : running) {
            PlanetEntity colony = effect.getPlanetId() == null ? null : colonies.get(effect.getPlanetId());
            PlayerEntity owner = effect.getPlayerId() == null ? null : players.get(effect.getPlayerId());
            boolean last = context.turn() >= effect.getEndTurn();
            switch (effect.getKind()) {
                case PLAGUE -> {
                    if (colony != null && (context.turn() - effect.getStartTurn()) % 2 == 0 && colony.getPopulation() > 1) {
                        colony.setPopulation(colony.getPopulation() - 1);
                    }
                    if (last && colony != null) {
                        report(context, colony.getOwnerPlayerId(), new MessageKey("turn.galactic.plagueCured",
                                effect.getKind(), colony.getName()));
                    }
                }
                case POPULATION_BOOM -> {
                    if (last && colony != null) {
                        report(context, colony.getOwnerPlayerId(), new MessageKey("turn.galactic.boomEnded",
                                effect.getKind(), colony.getName()));
                    }
                }
                case WARP_BEAST -> {
                    if (owner != null && random.nextInt(100) < BEAST_BITE_PERCENT) {
                        FleetEntity prey = travelling(context, owner, random);
                        if (prey != null) {
                            MessageKey lost = destroyShip(context, prey, GalacticEvent.WARP_BEAST, random);
                            if (lost != null) {
                                report(context, owner.getId(), lost);
                            }
                        }
                    }
                    if (last && owner != null) {
                        report(context, owner.getId(), new MessageKey("turn.galactic.beastGone", effect.getKind()));
                    }
                }
                case COMET -> {
                    if (last && colony != null) {
                        comet(context, effect, colony, random);
                    }
                }
                case MONSTER_RAID -> {
                    if (last && colony != null && effect.getMonster() != null) {
                        MessageKey story = strike(context, effect, colony, random);
                        if (story != null) {
                            report(context, colony.getOwnerPlayerId(), story);
                        }
                    }
                }
                case SUPERNOVA -> {
                    if (last) {
                        supernova(context, effect);
                    }
                }
                case HYPERSPACE_FLUX -> {
                    if (last) {
                        for (PlayerEntity player : context.players()) {
                            report(context, player.getId(), new MessageKey("turn.galactic.fluxEnded", effect.getKind()));
                        }
                        effects.forget(context.game().getId());
                    }
                }
                case SPACETIME_ANOMALY, EEL_BLOCKADE -> {
                    if (last) {
                        String system = systemName(context, effect.getStarSystemId());
                        context.colonies().stream()
                                .filter(planet -> effect.getStarSystemId().equals(planet.getStarSystem().getId()))
                                .map(PlanetEntity::getOwnerPlayerId)
                                .distinct()
                                .forEach(id -> report(context, id, new MessageKey("turn.galactic.anomalyEnded",
                                        effect.getKind(), system)));
                    }
                }
                default -> {
                }
            }
            if (last || (effect.getPlanetId() != null && colony == null)) {
                // Сработало, кончилось или колонии больше нет — событие гасится.
                effect.setActive(Boolean.FALSE);
                effectRepository.save(effect);
                effects.active(context).remove(effect);
            }
        }
    }

    private void report(TurnContext context, UUID playerId, MessageKey story) {
        if (playerId != null) {
            context.report().add(playerId, "GALACTIC", story);
        }
    }

    /**
     * Комета — MOO II: «Unless the Empire military can destroy it, the colony will be destroyed». Боевой флот хозяина
     * в системе на последнем ходу разбивает её; иначе удар уносит половину жителей и одну постройку (колонию
     * целиком событие не уничтожает — это было бы слишком для беды, которую нечем отвести без флота).
     */
    private void comet(TurnContext context, com.sddnw.server.domain.entity.GalacticEffectEntity effect,
                       PlanetEntity colony, Random random) {
        UUID owner = colony.getOwnerPlayerId();
        if (armedPower(context, owner, colony.getStarSystem().getId()) > 0) {
            report(context, owner, new MessageKey("turn.galactic.cometDestroyed", effect.getKind(), colony.getName()));
            return;
        }
        int lost = Math.max(1, colony.getPopulation() / 2);
        colony.setPopulation(Math.max(1, colony.getPopulation() - lost));
        String ruined = ruin(colony, random);
        report(context, owner, ruined == null
                ? new MessageKey("turn.galactic.cometHit", effect.getKind(), colony.getName(), lost)
                : new MessageKey("turn.galactic.cometHitRuined", effect.getKind(), colony.getName(), lost,
                        CatalogTexts.building(ruined)));
    }

    /**
     * Сверхновая — MOO II: «star has gone supernova, destroying most of the system and killing millions». Колонии
     * системы теряют три четверти жителей, а их миры становятся облучёнными.
     */
    private void supernova(TurnContext context, com.sddnw.server.domain.entity.GalacticEffectEntity effect) {
        String system = systemName(context, effect.getStarSystemId());
        for (PlanetEntity colony : context.colonies().stream()
                .filter(planet -> effect.getStarSystemId().equals(planet.getStarSystem().getId()))
                .sorted(GameOrder.PLANETS)
                .toList()) {
            int lost = colony.getPopulation() * 3 / 4;
            colony.setPopulation(Math.max(1, colony.getPopulation() - lost));
            changeClimate(context, colony, PlanetClimate.RADIATED);
            report(context, colony.getOwnerPlayerId(), new MessageKey("turn.galactic.supernovaHit",
                    effect.getKind(), system, colony.getName(), lost));
        }
    }

    /** Сила стоящих боевых флотов игрока в системе — та же, что у быстрого боя. */
    private int armedPower(TurnContext context, UUID owner, UUID systemId) {
        PlayerEntity player = context.players().stream().filter(one -> one.getId().equals(owner)).findFirst().orElse(null);
        if (player == null) {
            return 0;
        }
        return fleetRepository.findAllByOwnerPlayerId(owner).stream()
                .filter(fleet -> systemId.equals(fleet.getStarSystemId()) && fleet.getTargetSystemId() == null)
                .mapToInt(fleet -> fleetService.power(fleet, player))
                .sum();
    }

    /**
     * Налёт космического чудища — события MOO II: бродячие амёба, кристалл, угорь, гидра и дракон идут на колонию.
     * С 23.10.2026 (журнал, пункт 45) чудище не бьёт сразу, а объявляется на подлёте: через
     * {@link #RAID_APPROACH_TURNS} хода оно придёт ({@link #strike}), и за это время хозяин может поставить в систему
     * флот или — от дракона — откупиться ({@link #bribe}). По карте оно не ходит: это отступление, см. константу.
     */
    private MessageKey raid(TurnContext context, PlayerEntity player, List<PlanetEntity> colonies,
                            GalacticEvent event, Random random) {
        // Родной мир налёт не трогает (решение хозяина проекта 22.10.2026): налёт амёбы на 28-м ходу делал столицу
        // ядовитой, население падало до одного, и партия кончалась, не начавшись. Империя из одной столицы налёта
        // не получает вовсе.
        PlanetEntity colony = any(colonies.stream()
                .filter(planet -> !Boolean.TRUE.equals(planet.getHomeworld()))
                .toList(), random);
        if (colony == null) {
            return null;
        }
        List<SpaceMonster> raiders = SpaceMonster.all().stream().filter(kind -> kind != SpaceMonster.GUARDIAN).toList();
        int total = raiders.stream().mapToInt(SpaceMonster::getWeight).sum();
        int roll = random.nextInt(total);
        SpaceMonster monster = raiders.get(raiders.size() - 1);
        for (SpaceMonster kind : raiders) {
            roll -= kind.getWeight();
            if (roll < 0) {
                monster = kind;
                break;
            }
        }
        if (lastingOn(context, colony.getId())) {
            return null;
        }
        start(context, event, player, colony, RAID_APPROACH_TURNS);
        effects.active(context).getLast().setMonster(monster);
        return new MessageKey(monster == SpaceMonster.DRAGON ? "turn.galactic.raidApproachDragon" : "turn.galactic.raidApproach",
                event, monster, colony.getName(), RAID_APPROACH_TURNS, DRAGON_BRIBE);
    }

    /**
     * Чудище пришло — стоящий в системе флот хозяина сильнее него: оно повержено («In a glorious battle…»), слабее —
     * колония несёт урон по нраву чудища (строки оригинала): амёба делает мир ядовитым, кристалл выкашивает жителей,
     * оставляя постройки, гидра и дракон убивают половину, дракон ещё и рушит постройку, угорь блокирует систему —
     * колонии там не строят.
     */
    private MessageKey strike(TurnContext context, com.sddnw.server.domain.entity.GalacticEffectEntity effect,
                              PlanetEntity colony, Random random) {
        GalacticEvent event = effect.getKind();
        SpaceMonster monster = effect.getMonster();
        UUID owner = colony.getOwnerPlayerId();
        PlayerEntity player = context.players().stream().filter(one -> one.getId().equals(owner)).findFirst().orElse(null);
        if (player == null) {
            return null;
        }
        if (armedPower(context, player.getId(), colony.getStarSystem().getId()) > monster.getStrength()) {
            activity.record(context.game().getId(), player.getId(), EmpireActivityService.MONSTER);
            return new MessageKey("turn.galactic.raidRepelled", event, monster, colony.getName());
        }
        return switch (monster) {
            case AMOEBA -> {
                changeClimate(context, colony, PlanetClimate.TOXIC);
                yield new MessageKey("turn.galactic.raidAmoeba", event, colony.getName());
            }
            case CRYSTAL -> {
                int lost = Math.max(0, colony.getPopulation() - 1);
                colony.setPopulation(colony.getPopulation() - lost);
                yield new MessageKey("turn.galactic.raidCrystal", event, colony.getName(), lost);
            }
            case EEL -> {
                if (systemLasting(context, colony.getStarSystem().getId())) {
                    yield null;
                }
                start(context, GalacticEvent.EEL_BLOCKADE, player, colony, EEL_TURNS);
                yield new MessageKey("turn.galactic.raidEel", event, colony.getStarSystem().getName(), EEL_TURNS);
            }
            default -> {
                int lost = Math.max(1, colony.getPopulation() / 2);
                colony.setPopulation(Math.max(1, colony.getPopulation() - lost));
                String ruined = monster == SpaceMonster.DRAGON ? ruin(colony, random) : null;
                yield ruined == null
                        ? new MessageKey("turn.galactic.raidKilled", event, monster, colony.getName(), lost)
                        : new MessageKey("turn.galactic.raidKilledRuined", event, monster, colony.getName(), lost,
                                CatalogTexts.building(ruined));
            }
        };
    }

    /**
     * Откуп от дракона — 500 gc (журнал, пункт 45, MOO II): дракон на подлёте берёт золото и улетает. Только хозяин
     * колонии, только дракон, только пока он в пути и казна позволяет.
     */
    @org.springframework.transaction.annotation.Transactional
    public void bribe(PlayerEntity player, UUID effectId) {
        com.sddnw.server.domain.entity.GalacticEffectEntity effect = effectRepository.findById(effectId)
                .filter(one -> Boolean.TRUE.equals(one.getActive()))
                .filter(one -> one.getKind() == GalacticEvent.MONSTER_RAID && one.getMonster() == SpaceMonster.DRAGON)
                .filter(one -> player.getId().equals(one.getPlayerId()))
                .orElseThrow(() -> new com.sddnw.server.web.error.ConflictException("galactic.bribe.none"));
        if (player.getCredits() < DRAGON_BRIBE) {
            throw new com.sddnw.server.web.error.ConflictException("galactic.bribe.money", DRAGON_BRIBE);
        }
        player.setCredits(player.getCredits() - DRAGON_BRIBE);
        // Игрок пришёл из контроллера вне этой транзакции — казну сохраняем явно.
        playerRepository.save(player);
        effect.setActive(Boolean.FALSE);
        effectRepository.save(effect);
        log.info("Игрок {} откупился от дракона за {} gc", player.getName(), DRAGON_BRIBE);
    }

    /** Чудища, идущие на колонии игрока, — для экрана колонии (журнал, пункт 45); имя — на языке запроса. */
    public List<com.sddnw.server.dto.MonsterThreatDto> threats(PlayerEntity player, Integer turn,
                                                               java.util.function.Function<SpaceMonster, String> label) {
        return effectRepository.findAllByGameIdAndKindAndActiveTrue(player.getGame().getId(), GalacticEvent.MONSTER_RAID)
                .stream()
                .filter(one -> player.getId().equals(one.getPlayerId()) && one.getMonster() != null)
                .map(one -> new com.sddnw.server.dto.MonsterThreatDto(one.getId(), one.getPlanetId(),
                        one.getMonster().name(), label.apply(one.getMonster()), Math.max(1, one.getEndTurn() - turn),
                        one.getMonster() == SpaceMonster.DRAGON ? DRAGON_BRIBE : null))
                .toList();
    }

    /** Технология в подарок: находка древнего корабля и тайный эксперимент. */
    private MessageKey gift(PlayerEntity player, Integer turn, Random random, Boolean wholeLevel,
                            GalacticEvent event) {
        List<AcquiredTechnologyDto> gained =
                researchService.grantGift(player, turn, random, wholeLevel);
        if (gained.isEmpty()) {
            return null;
        }
        return new MessageKey("turn.galactic.gift", event,
                gained.stream()
                        .map(one -> CatalogTexts.tech(one.optionCode()))
                        .collect(Collectors.joining(", ")));
    }

    /**
     * Династический брак и дипломатическое убийство — п. 15: событие двигает доверие с
     * одним из знакомых соседей. Незнакомым событие не достаётся: ссорить и мирить не с
     * кем, и рассказать игроку было бы не о чем.
     */
    private MessageKey trust(TurnContext context, PlayerEntity player, Integer change,
                             GalacticEvent event) {
        /*
          СОСЕД БЕРЁТСЯ ПЕРВЫМ, и порядок здесь — часть правил.

          Прежде список сортировался по идентификатору другой империи, приведённому к
          строке, и приписка рядом уверяла, будто это законно: идентификатор, дескать,
          участвует ЗНАЧЕНИЕМ, одинаковым в обоих прогонах. Это неправда. Идентификатор
          игрока — случайный UUID, выданный при заведении партии, и во ВТОРОМ прогоне того
          же зерна он другой: строки сортируются как попало, и брак с убийством достаются
          разным парам империй.

          Измерено 26.09.2026 (зерно 3, SMALL, шесть империй, ходы по одному): на 93-м ходу
          «династический брак» в одном прогоне поднял доверие паре 2–5, в другом паре 3–5, а
          дальше разошлось всё — у пары с договором о науке появилась прибавка к
          исследованиям, и с 95-го хода две империи считали по семь очков науки в ход
          сверх другого прогона.

          Ключ — МЕСТО другой империи: оно задано составом партии и от идентификаторов строк
          не зависит (см. GameOrder о том, почему ни id, ни строковая колонка ключом не
          годятся). Места берутся из хода, уже загруженными.
        */
        Map<UUID, Integer> slots = new HashMap<>();
        context.players().forEach(one -> slots.put(one.getId(), one.getSlot()));
        List<DiplomacyRelationEntity> relations = new ArrayList<>(
                relationRepository.findAllByPlayerId(player.getId()));
        if (relations.isEmpty()) {
            return null;
        }
        relations.sort(Comparator.comparing(
                one -> slots.getOrDefault(one.getOtherPlayerId(), Integer.MAX_VALUE)));
        DiplomacyRelationEntity mine = relations.get(0);
        DiplomacyRelationEntity theirs = relationRepository
                .findByPlayerIdAndOtherPlayerId(mine.getOtherPlayerId(), player.getId())
                .orElse(null);
        // Двигаются оба доверия: событие про отношения двух империй, а не про мнение одной.
        mine.setTrust(clamp(mine.getTrust() + change));
        if (theirs != null) {
            theirs.setTrust(clamp(theirs.getTrust() + change));
            relationRepository.save(theirs);
        }
        relationRepository.save(mine);
        // С КЕМ — называется (backlog-promo, пункт 6): «отношения с соседом испортились»
        // при трёх соседях не говорит, с кем теперь осторожнее.
        String neighbour = context.players().stream()
                .filter(one -> one.getId().equals(mine.getOtherPlayerId()))
                .map(PlayerEntity::getName)
                .findFirst()
                .orElse("");
        return new MessageKey(change > 0
                ? "turn.galactic.trustUpWith"
                : "turn.galactic.trustDownWith", event, neighbour);
    }

    /** Уничтожает один корабль флота; флот без кораблей исчезает. */
    private MessageKey destroyShip(TurnContext context, FleetEntity fleet, GalacticEvent event,
                                   Random random) {
        // Корабль выбирается ИНДЕКСОМ, а `ORDER BY id` выборки это случайный UUID строки —
        // порядок здесь задаёт GameOrder.fleetShips, по самим проектам.
        Map<UUID, ShipDesignEntity> designs = shipDesignService.designsOfGame(fleet.getGameId());
        List<FleetShipEntity> composition = fleetShipRepository
                .findAllByFleetIdOrderByIdAsc(fleet.getId()).stream()
                .sorted(GameOrder.fleetShips(designs))
                .toList();
        if (composition.isEmpty()) {
            return null;
        }
        FleetShipEntity group = composition.get(random.nextInt(composition.size()));
        group.lose(1);
        if (group.getShips() <= 0) {
            fleetShipRepository.delete(group);
        } else {
            fleetShipRepository.save(group);
        }
        fleet.setShips(fleet.getShips() - 1);
        if (fleet.getShips() <= 0) {
            fleetRepository.delete(fleet);
        } else {
            fleetRepository.save(fleet);
        }
        // Какой корабль и где — называется (backlog-promo, пункт 6): «корабль погиб» без
        // имени заставляет игрока самому перебирать флоты, гадая, что пропало.
        ShipDesignEntity design = designs.get(group.getDesignId());
        return new MessageKey("turn.galactic.explodedShipAt", event,
                design == null ? "" : design.getName(),
                systemName(context, fleet.getStarSystemId()));
    }

    /**
     * Сносит одну постройку колонии; {@code null} — сносить нечего.
     * <p>
     * Постройка выбирается ИНДЕКСОМ, поэтому список сортируется по коду — по той же причине,
     * по которой сортируются флоты в {@link #fleetOrder}: выборка порядка не задаёт, он
     * достаётся базе, а код здания приходит из справочника и в двух прогонах одной партии
     * один и тот же. Измерено 26.09.2026: две одинаковые партии теряли к «ужасной аварии»
     * РАЗНЫЕ постройки одной и той же колонии — в одной сгорел завод, в другой звёздная
     * база, — и с 101-го хода партия расходилась сама с собой.
     * <p>
     * <b>Столица не рушится</b> (08.10.2026): её нельзя продать и нельзя построить вторую, а
     * утрата бьёт по морали ВСЕХ колоний (`CapitolRules`). Снесённая землетрясением, она
     * оставляла империю без пути назад: сквозной прогон поймал Псилонов с моралью −55 % и нулём
     * производства на родном мире. Престол уходит только с колонией — захватом.
     */
    private String ruin(PlanetEntity colony, Random random) {
        List<PlanetBuildingEntity> buildings = buildingRepository.findAllByPlanetId(colony.getId())
                .stream()
                .filter(building -> !CapitolRules.CODE.equals(building.getBuildingCode()))
                .sorted(Comparator.comparing(PlanetBuildingEntity::getBuildingCode))
                .toList();
        if (buildings.isEmpty()) {
            return null;
        }
        PlanetBuildingEntity building = buildings.get(random.nextInt(buildings.size()));
        buildingRepository.delete(building);
        return building.getBuildingCode();
    }

    /** Колония с худшим климатом: сдвиг оси выправляет именно её — там от него больше проку. */
    private PlanetEntity worstClimate(List<PlanetEntity> colonies) {
        return colonies.stream()
                .filter(colony -> colony.getClimate().getTerraformOrder() > 0)
                .min(Comparator.comparingInt(colony -> colony.getClimate().getTerraformOrder()))
                .orElse(null);
    }

    private PlanetEntity any(List<PlanetEntity> colonies, Random random) {
        return colonies.isEmpty() ? null : colonies.get(random.nextInt(colonies.size()));
    }

    /**
     * Порядок флотов для жребия — п. 11.1, этап 0 балансировки.
     * <p>
     * Флот выбирается ИНДЕКСОМ ({@code fleets.get(random.nextInt(...))}), а выборка флотов
     * порядка не задаёт: он достаётся базе, то есть случайным идентификаторам строк. Две
     * одинаковые партии теряли к воронке искривления РАЗНЫЕ флоты и дальше расходились.
     * Ключ игровой: ход создания, потом имя звезды, на которой флот стоит (см. GameOrder о
     * том, почему ни идентификатор строки, ни строковая колонка базы ключом не годятся).
     */
    private Comparator<FleetEntity> fleetOrder(TurnContext context) {
        Map<UUID, String> names = context.systems().stream()
                .collect(Collectors.toMap(StarSystemEntity::getId, StarSystemEntity::getName,
                        (first, second) -> first));
        // Курс и размер — последними ключами: два флота одного игрока, заведённых в один ход
        // у одной звезды, ключами выше не различаются, а сортировка устойчива и оставила бы
        // их в порядке выборки, то есть в порядке случайных идентификаторов строк.
        return Comparator.comparing(FleetEntity::getCreatedTurn)
                .thenComparing(fleet -> names.getOrDefault(fleet.getStarSystemId(), ""))
                .thenComparing(fleet -> names.getOrDefault(fleet.getTargetSystemId(), ""))
                .thenComparing(FleetEntity::getShips);
    }

    /** Любой стоящий флот игрока: взрыв застаёт корабль и на стоянке. */
    private FleetEntity anyFleet(TurnContext context, PlayerEntity player, Random random) {
        List<FleetEntity> fleets = fleetRepository.findAllByOwnerPlayerId(player.getId()).stream()
                .filter(fleet -> fleet.getShips() > 0)
                .sorted(fleetOrder(context))
                .toList();
        return fleets.isEmpty() ? null : fleets.get(random.nextInt(fleets.size()));
    }

    /** Флот в пути: червоточина и воронка искривления случаются только с такими. */
    /**
     * Название системы для отчёта хода.
     * <p>
     * Берётся из уже вычитанной ходом галактики, а не своей выборкой. Без него в тексте
     * стоял ИДЕНТИФИКАТОР системы: «флот у системы 748cf6c1-…» — игроку такая строка не
     * говорит ничего. Названия нет только у системы, которой нет.
     */
    private String systemName(TurnContext context, UUID systemId) {
        return context.systems().stream()
                .filter(system -> system.getId().equals(systemId))
                .map(StarSystemEntity::getName)
                .findFirst()
                .orElseGet(() -> messages.get("turn.system.unnamed"));
    }

    private FleetEntity travelling(TurnContext context, PlayerEntity player, Random random) {
        List<FleetEntity> fleets = fleetRepository.findAllByOwnerPlayerId(player.getId()).stream()
                .filter(fleet -> fleet.getTargetSystemId() != null && fleet.getArrivalTurn() != null)
                .sorted(fleetOrder(context))
                .toList();
        return fleets.isEmpty() ? null : fleets.get(random.nextInt(fleets.size()));
    }

    /**
     * Соседняя ступень богатства недр; {@code null} — дальше некуда.
     * <p>
     * Ступени берутся по выработке на рабочего, а не по порядку в перечислении: перечисление
     * заведено не по возрастанию, и полагаться на него было бы ошибкой.
     */
    private MineralRichness shift(MineralRichness from, int step) {
        if (from == null) {
            return null;
        }
        List<MineralRichness> ladder = java.util.Arrays.stream(MineralRichness.values())
                .sorted(Comparator.comparingInt(MineralRichness::getProductionPerWorker))
                .toList();
        int index = ladder.indexOf(from) + step;
        return index < 0 || index >= ladder.size() ? null : ladder.get(index);
    }

    /** Ступень климата вниз по цепочке терраформирования; {@code null} — портить нечего. */
    private PlanetClimate worsen(PlanetClimate from) {
        if (from == null || from.getTerraformOrder() <= 1) {
            return null;
        }
        return java.util.Arrays.stream(PlanetClimate.values())
                .filter(climate -> climate.getTerraformOrder().equals(from.getTerraformOrder() - 1))
                .findFirst()
                .orElse(null);
    }

    private Integer clamp(Integer trust) {
        return Math.max(0, Math.min(100, trust));
    }
}
