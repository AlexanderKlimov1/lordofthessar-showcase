package com.sddnw.server.service;

import com.sddnw.server.domain.RaceEffects;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerTechnologyEntity;
import com.sddnw.server.domain.entity.SpyEntity;
import com.sddnw.server.domain.enums.SpyMission;
import com.sddnw.server.dto.AssignSpyRequest;
import com.sddnw.server.dto.EspionageDto;
import com.sddnw.server.dto.SpyDto;
import com.sddnw.server.repository.PlanetRepository;
import com.sddnw.server.repository.PlayerRepository;
import com.sddnw.server.repository.PlayerTechnologyRepository;
import com.sddnw.server.repository.SpyRepository;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.ForbiddenException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Шпионаж — п. 13.
 * <p>
 * Шпионов строят колонии (проект «Шпион», исследований не требует). Дальше агент либо
 * работает дома — и тогда прибавляет к общему запасу очков разведки империи, на которые
 * идут вылазки в чужие системы (п. 15), — либо отправляется к сопернику с заданием.
 * <p>
 * Отправленные агенты каждый ход бросают кости против защиты цели, как в MOO II ({@link EspionageRules},
 * 22.10.2026; прежде агент копил очки, и защита без бонусов строя обнулялась): кража технологии забирает у
 * соперника то, чего империя ещё не знает, саботаж срывает стройку одной из его колоний. Удавшаяся операция —
 * всегда дипломатический скандал: доверие пострадавшего падает.
 * <p>
 * <b>Контрразведка.</b> Агент на защите очков империи не приносит — он прибавляет к защите ({@link
 * EspionageRules#defence}). Каждый ход у каждой цели идёт и стычка шпионов: проигравший её агент защиты гибнет,
 * проигравший шпион пойман, и его хозяин получает дипломатический скандал. «Убийца» защиты сверх того может
 * снять одного шпиона до бросков (+2…+18 % в ход).
 */
@Service
public class EspionageService {

    private static final Logger log = LoggerFactory.getLogger(EspionageService.class);

    /** Очков шпионажа за ход у империи без расовых поправок и шпионов. */
    private static final int BASE_POINTS_PER_TURN = 1;

    /** Сколько очков приносит шпион: дома — империи, у соперника — своей операции. */
    private static final int POINTS_PER_SPY = 1;

    /** Насколько падает доверие пострадавшей стороны после удавшейся операции. */
    private static final int INCIDENT_TRUST_PENALTY = 15;

    /**
     * Насколько падает доверие к хозяину пойманного агента.
     * <p>
     * Меньше, чем за удавшуюся операцию: пойманный шпион — обида, но не ущерб.
     */
    private static final int CAUGHT_TRUST_PENALTY = 10;

    private final Messages messages;
    private final SpyRepository spyRepository;
    private final EmpireActivityService activity;
    private final PlayerRepository playerRepository;
    private final PlayerTechnologyRepository technologyRepository;
    private final PlanetRepository planetRepository;
    private final RaceService raceService;
    private final DiplomacyService diplomacyService;
    private final LeaderBonusService leaderBonuses;
    private final ResearchCatalog researchCatalog;

    public EspionageService(Messages messages,
                            SpyRepository spyRepository,
                            PlayerRepository playerRepository,
                            PlayerTechnologyRepository technologyRepository,
                            PlanetRepository planetRepository,
                            RaceService raceService,
                            DiplomacyService diplomacyService,
                            LeaderBonusService leaderBonuses,
                            EmpireActivityService activity,
                            ResearchCatalog researchCatalog) {
        this.messages = messages;
        this.researchCatalog = researchCatalog;
        this.leaderBonuses = leaderBonuses;
        this.activity = activity;
        this.spyRepository = spyRepository;
        this.playerRepository = playerRepository;
        this.technologyRepository = technologyRepository;
        this.planetRepository = planetRepository;
        this.raceService = raceService;
        this.diplomacyService = diplomacyService;
    }

    /**
     * Сколько очков разведки империя набирает за ход — п. 13.
     * <p>
     * Считаются только агенты дома: отправленный к сопернику работает на свою операцию,
     * а поставленный на контрразведку — ловит чужих. Ниже нуля не опускается: плохие
     * шпионы просто не приносят ничего, а не отнимают уже накопленное.
     * <p>
     * Лидер-шпион («Мастер шпионажа») добавляет проценты ко всему набранному, где бы он
     * ни служил, — п. 6: в MOO II его надбавка идёт всей империи, а не одной колонии.
     */
    public Integer pointsPerTurn(RaceEffects race, Integer spiesAtHome, Integer leaderPercent) {
        int base = Math.max(0, BASE_POINTS_PER_TURN + race.espionagePoints()
                + POINTS_PER_SPY * spiesAtHome);
        return base * (100 + leaderPercent) / 100;
    }

    /**
     * Бонус защиты империи от чужих шпионов — п. 13 ({@link EspionageRules#defence}): агенты на защите, раса,
     * строй (п. 14: диктатура и объединение крепче держат своё, демократия слабее), подготовка от изученного (в
     * MOO II она «for both Spies and Agents») и лидеры «Убийца» и «Телепат» (+2…+18). <i>Отступление:</i> строй
     * у нас ступенями по 10, и Империум с объединением дают +20 и +10 вместо +15 оригинала.
     */
    public Integer defense(PlayerEntity player, List<SpyEntity> ownSpies, Integer leaders, Integer training) {
        long counters = ownSpies.stream().filter(spy -> spy.getMission() == SpyMission.COUNTER).count();
        RaceEffects race = raceService.effects(player);
        return EspionageRules.defence((int) counters, race.espionagePoints(), race.espionageDefensePoints(),
                training, leaders);
    }

    /** Бонус нападения шпионов империи у одной цели — {@link EspionageRules#attack}. */
    private Integer attack(RaceEffects race, Integer spies, Integer training, LeaderBonusService.Bonuses bonuses) {
        return EspionageRules.attack(spies, race.espionagePoints(), training, bonuses.empireValue("SPY_MASTER"));
    }

    private static int threshold(SpyMission mission) {
        return switch (mission) {
            case SABOTAGE -> EspionageRules.SABOTAGE_THRESHOLD;
            case STEAL_FRAME, SABOTAGE_FRAME -> EspionageRules.FRAME_THRESHOLD;
            default -> EspionageRules.STEAL_THRESHOLD;
        };
    }

    /** Шпионы у цели: всё, что отправлено к сопернику, — с операцией или затаившись. */
    private static boolean abroad(SpyEntity spy) {
        return spy.getTargetPlayerId() != null
                && spy.getMission() != SpyMission.HOME && spy.getMission() != SpyMission.COUNTER;
    }

    /**
     * Подготовка разведки от изученного — п. 13 (перенос MOO II): нейросканер и сеть кибербезопасности дают по
     * +10, псионика +10, скрытный костюм +10, телепатическая подготовка +5 «for both Spies and Agents». С
     * 22.10.2026 — прямо единицами оригинала: броски шпионажа идут по его шкале ({@link EspionageRules}).
     */
    public Integer techPoints(Collection<String> technologyCodes) {
        return Math.max(0, researchCatalog.effectsOf(technologyCodes).espionageTraining());
    }

    private Integer techPoints(UUID playerId) {
        return techPoints(technologyRepository.findAllByPlayerIdIn(List.of(playerId)).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .toList());
    }

    /** Состояние разведки игрока для клиента — п. 13. */
    public EspionageDto state(PlayerEntity player) {
        RaceEffects race = raceService.effects(player);
        List<SpyEntity> spies = spyRepository.findAllByOwnerPlayerId(player.getId());
        Map<UUID, PlayerEntity> targets = targetsOf(spies);
        LeaderBonusService.Bonuses bonuses = leaderBonuses.of(player.getId());
        Integer training = techPoints(player.getId());
        // Удача операции за ход у каждой цели — подсказка агенту (п. 13): защита цели считается её же правилом.
        Map<String, Integer> chances = new java.util.HashMap<>();
        spies.stream()
                .filter(spy -> abroad(spy) && spy.getMission() != SpyMission.HIDE)
                .collect(Collectors.groupingBy(spy -> spy.getTargetPlayerId() + "|" + spy.getMission(),
                        java.util.LinkedHashMap::new, Collectors.toList()))
                .forEach((key, group) -> {
                    SpyEntity first = group.getFirst();
                    PlayerEntity target = targets.get(first.getTargetPlayerId());
                    if (target == null) {
                        return;
                    }
                    int defence = defense(target, spyRepository.findAllByOwnerPlayerId(target.getId()),
                            espionageDefence(leaderBonuses.of(target.getId())), techPoints(target.getId()));
                    chances.put(key, EspionageRules.chancePercent(attack(race, group.size(), training, bonuses),
                            defence, threshold(first.getMission())));
                });

        return new EspionageDto(
                player.getEspionagePoints(),
                pointsPerTurn(race, atHome(spies).size(), bonuses.empireValue("SPY_MASTER")),
                race.espionagePoints(),
                spies.size(),
                defense(player, spies, espionageDefence(bonuses), training),
                spies.stream()
                        .sorted(Comparator.comparing(SpyEntity::getCreatedTurn))
                        .map(spy -> toDto(spy, targets,
                                chances.get(spy.getTargetPlayerId() + "|" + spy.getMission())))
                        .toList());
    }

    /**
     * Отправляет шпиона к сопернику или возвращает его домой — п. 13.
     * <p>
     * Отправить можно только к знакомой империи: о незнакомой известно лишь то, что она
     * существует, и адреса у агента нет.
     */
    @Transactional
    public SpyDto assign(PlayerEntity player, AssignSpyRequest request, Integer turn) {
        SpyEntity spy = spyRepository.findById(request.spyId())
                .orElseThrow(() -> new NotFoundException("spy.notFound", request.spyId()));
        if (!player.getId().equals(spy.getOwnerPlayerId())) {
            throw new ForbiddenException("spy.notYours");
        }

        // Дома и на контрразведке агент работает у себя: цель ему не нужна. Затаившийся — у цели, она нужна.
        if (request.mission() == SpyMission.HOME || request.mission() == SpyMission.COUNTER) {
            spy.setTargetPlayerId(null);
            spy.setMission(request.mission());
            spy.setPoints(0);
            spyRepository.save(spy);
            log.info("Игрок {} поставил шпиона на «{}»", player.getName(), request.mission().getLabel());
            return toDto(spy, Map.of(), null);
        }

        if (request.targetPlayerId() == null) {
            throw new ConflictException("spy.targetRequired");
        }
        if (request.targetPlayerId().equals(player.getId())) {
            throw new ConflictException("spy.selfTarget");
        }
        // Знакомство обязательно: о незнакомой империи не известно даже, где её искать.
        diplomacyService.requireKnown(player.getId(), request.targetPlayerId());

        PlayerEntity target = playerRepository.findById(request.targetPlayerId())
                .orElseThrow(() -> new NotFoundException("empire.notFound", request.targetPlayerId()));

        // Смена задания начинает подготовку заново: наработки под кражу не годятся для саботажа.
        if (!request.targetPlayerId().equals(spy.getTargetPlayerId()) || spy.getMission() != request.mission()) {
            spy.setPoints(0);
        }
        spy.setTargetPlayerId(request.targetPlayerId());
        spy.setMission(request.mission());
        spyRepository.save(spy);

        log.info("Игрок {} отправил шпиона к {} с заданием {} на ходу {}",
                player.getName(), target.getName(), request.mission().getLabel(), turn);
        return toDto(spy, Map.of(target.getId(), target), null);
    }

    /**
     * Ход шпионов — п. 13: агенты дома пополняют запас империи, отправленные копят на
     * операцию и делают её, как только набрали.
     * <p>
     * Игроки и колонии берутся из контекста хода: галактика на ход вычитывается один раз,
     * и саботажу незачем читать её заново. Туда же уходят события — их увидят обе стороны:
     * и тот, чей агент сработал, и тот, кого обокрали.
     */
    @Transactional
    public void advance(TurnContext context) {
        List<PlayerEntity> players = context.players();
        Integer turn = context.turn();
        Map<UUID, PlayerEntity> byId = players.stream()
                .collect(Collectors.toMap(PlayerEntity::getId, Function.identity()));
        // Список ИЗМЕНЯЕМЫЙ: ниже из него вычёркиваются пойманные агенты
        // ({@code spies.removeAll(caught)}), а `Stream.toList` отдаёт неизменяемый.
        List<SpyEntity> spies = new ArrayList<>(
                spyRepository.findAllByOwnerPlayerIdIn(byId.keySet()).stream()
                        .sorted(GameOrder.SPIES)
                        .toList());
        Map<UUID, List<SpyEntity>> byOwner = spies.stream()
                .collect(Collectors.groupingBy(SpyEntity::getOwnerPlayerId));
        // Лидеры всех империй — одной выборкой: запрос «на игрока» изнутри посчитанного
        // хода заставляет Hibernate сбрасывать в базу всё, что ход успел изменить.
        Map<UUID, LeaderBonusService.Bonuses> officers = leaderBonuses.of(byId.keySet());

        // Подготовка от изученного — одной выборкой на всех: изнутри посчитанного хода запрос
        // «на игрока» сбрасывал бы в базу всё, что ход успел изменить.
        Map<UUID, Integer> training = new java.util.HashMap<>();
        technologyRepository.findAllByPlayerIdIn(byId.keySet()).stream()
                .collect(Collectors.groupingBy(PlayerTechnologyEntity::getPlayerId,
                        Collectors.mapping(PlayerTechnologyEntity::getOptionCode, Collectors.toList())))
                .forEach((id, codes) -> training.put(id, techPoints(codes)));

        // Контрразведка считается один раз на всех: она у империи общая — п. 13.
        Map<UUID, Integer> defenceByPlayer = players.stream()
                .collect(Collectors.toMap(PlayerEntity::getId,
                        player -> defense(player, byOwner.getOrDefault(player.getId(), List.of()),
                                espionageDefence(officers.getOrDefault(player.getId(),
                                        LeaderBonusService.Bonuses.empty())),
                                training.getOrDefault(player.getId(), 0))));

        // Кости — от зерна партии и хода: партия обязана повторяться (см. «Грабли» о порядке).
        java.util.Random random = new java.util.Random(context.game().getSeed() * 61L + turn * 67L);
        // Агенты на защите — изменяемым списком: убитый в стычке ослабляет защиту и для следующих в этом ходу.
        Map<UUID, List<SpyEntity>> counters = new java.util.HashMap<>();
        byOwner.forEach((owner, own) -> counters.put(owner, new ArrayList<>(own.stream()
                .filter(spy -> spy.getMission() == SpyMission.COUNTER).toList())));
        List<SpyEntity> caught = new ArrayList<>();
        for (PlayerEntity player : players) {
            List<SpyEntity> own = byOwner.getOrDefault(player.getId(), List.of());
            RaceEffects race = raceService.effects(player);

            LeaderBonusService.Bonuses bonuses = officers.getOrDefault(
                    player.getId(), LeaderBonusService.Bonuses.empty());
            player.setEspionagePoints(player.getEspionagePoints()
                    + pointsPerTurn(race, atHome(own).size(), bonuses.empireValue("SPY_MASTER")));
            // Число агентов империи держим в согласии с их строками: по нему считает
            // интерфейс и живут сохранения, снятые до появления заданий.
            player.setSpies(own.size());

            // Шпионы у одной цели с одним заданием бросают вместе: в MOO II бонус дают все шпионы у соперника.
            Map<String, List<SpyEntity>> groups = own.stream()
                    .filter(EspionageService::abroad)
                    .collect(Collectors.groupingBy(spy -> spy.getTargetPlayerId() + "|" + spy.getMission(),
                            java.util.LinkedHashMap::new, Collectors.toList()));
            for (List<SpyEntity> group : groups.values()) {
                SpyEntity lead = group.getFirst();
                UUID targetId = lead.getTargetPlayerId();
                PlayerEntity target = byId.get(targetId);
                if (target == null) {
                    continue;
                }
                List<SpyEntity> agents = counters.computeIfAbsent(targetId, id -> new ArrayList<>());
                LeaderBonusService.Bonuses theirs = officers.getOrDefault(targetId, LeaderBonusService.Bonuses.empty());
                List<SpyEntity> active = new ArrayList<>(group);

                // «Убийца» защиты снимает одного шпиона до бросков: +2…+18 % в ход (руководство Orion2 Redone).
                int assassin = theirs.empireValue("ASSASSIN");
                if (assassin > 0 && random.nextInt(100) < assassin) {
                    caughtSpy(context, player, target, active.removeLast(), caught);
                    if (active.isEmpty()) {
                        continue;
                    }
                }

                RaceEffects targetRace = raceService.effects(target);
                int attack = attack(race, active.size(), training.getOrDefault(player.getId(), 0), bonuses);
                int defence = EspionageRules.defence(agents.size(), targetRace.espionagePoints(),
                        targetRace.espionageDefensePoints(), training.getOrDefault(targetId, 0),
                        espionageDefence(theirs));
                // Затаившийся операций не ведёт — только переживает стычку с прибавкой.
                boolean hiding = lead.getMission() == SpyMission.HIDE;
                if (!hiding && EspionageRules.succeeds(EspionageRules.roll(random), EspionageRules.roll(random),
                        attack, defence, threshold(lead.getMission()))) {
                    run(context, player, lead, target, random);
                }
                EspionageRules.Duel duel = EspionageRules.duel(EspionageRules.roll(random),
                        EspionageRules.roll(random), attack + (hiding ? EspionageRules.HIDE_BONUS : 0), defence);
                if (duel == EspionageRules.Duel.SPY_CAUGHT) {
                    caughtSpy(context, player, target, active.getLast(), caught);
                    // Почему поймали — называется (backlog-promo, пункт 6): бонусы обеих сторон.
                    context.report().add(player.getId(), "ESPIONAGE",
                            new MessageKey("turn.espionage.caughtBy", name(target), defence, attack));
                } else if (duel == EspionageRules.Duel.AGENT_KILLED && !agents.isEmpty()) {
                    caught.add(agents.removeLast());
                    context.report().add(targetId, "ESPIONAGE",
                            new MessageKey("turn.espionage.agentKilled", player.getName()));
                    context.report().add(player.getId(), "ESPIONAGE",
                            new MessageKey("turn.espionage.killedAgent", target.getName()));
                }
            }
        }

        spies.removeAll(caught);
        spyRepository.saveAll(spies);
        spyRepository.deleteAll(caught);
        for (SpyEntity lost : caught) {
            PlayerEntity owner = byId.get(lost.getOwnerPlayerId());
            owner.setSpies(Math.max(0, owner.getSpies() - 1));
        }
        playerRepository.saveAll(players);
    }

    /** Шпион пойман: скандал с его хозяином и строка тому, кто поймал. */
    private void caughtSpy(TurnContext context, PlayerEntity owner, PlayerEntity catcher, SpyEntity spy,
                           List<SpyEntity> caught) {
        caught.add(spy);
        diplomacyService.incident(catcher.getId(), owner.getId(), CAUGHT_TRUST_PENALTY);
        context.report().add(catcher.getId(), "ESPIONAGE",
                new MessageKey("turn.espionage.caughtTheirs", owner.getName()));
        log.info("Контрразведка {} поймала агента игрока {} на ходу {}", catcher.getName(), owner.getName(),
                context.turn());
    }

    /**
     * Надбавка лидеров к контрразведке — п. 6.
     * <p>
     * Способностей две («Убийца» и «Телепат»), и обе делают одно и то же: складываются,
     * а не спорят. Разными их держит справочник — в оригинале это разные лидеры.
     */
    private Integer espionageDefence(LeaderBonusService.Bonuses bonuses) {
        return bonuses.empireValue("ASSASSIN") + bonuses.empireValue("TELEPATH");
    }

    /** Новый агент, подготовленный колонией — п. 13. */
    @Transactional
    public SpyEntity recruit(UUID ownerPlayerId, Integer turn) {
        SpyEntity spy = new SpyEntity();
        spy.setOwnerPlayerId(ownerPlayerId);
        spy.setMission(SpyMission.HOME);
        spy.setPoints(0);
        spy.setCreatedTurn(turn);
        return spyRepository.save(spy);
    }

    /**
     * Операция агента: кража технологии или саботаж — п. 13. С подставой скандал достаётся третьей империи —
     * знакомой с целью и, при краже, не знающей украденного (классическое правило MOO II); такой не нашлось —
     * операция идёт без подставы, на свой страх.
     */
    private void run(TurnContext context, PlayerEntity owner, SpyEntity spy, PlayerEntity target,
                     java.util.Random random) {
        if (target == null) {
            return;
        }
        String stolen = null;
        Boolean done = switch (spy.getMission()) {
            case STEAL_TECH, STEAL_FRAME -> (stolen = stealTechnology(context, owner, target)) != null;
            case SABOTAGE, SABOTAGE_FRAME -> sabotage(context, target);
            case HOME, COUNTER, HIDE -> Boolean.FALSE;
        };
        if (Boolean.TRUE.equals(done)) {
            boolean framing = spy.getMission() == SpyMission.STEAL_FRAME || spy.getMission() == SpyMission.SABOTAGE_FRAME;
            PlayerEntity framed = framing ? scapegoat(context, owner, target, stolen, random) : null;
            if (framed != null) {
                diplomacyService.incident(target.getId(), framed.getId(), INCIDENT_TRUST_PENALTY);
                context.report().add(target.getId(), "ESPIONAGE",
                        new MessageKey("turn.espionage.blamed", framed.getName()));
                context.report().add(owner.getId(), "ESPIONAGE",
                        new MessageKey("turn.espionage.framed", framed.getName(), target.getName()));
            } else {
                diplomacyService.incident(target.getId(), owner.getId(), INCIDENT_TRUST_PENALTY);
            }
            // Счётчик стоит ЗДЕСЬ, а не внутри кражи: заданий два, а считался одно —
            // саботаж уходил мимо счёта, и прибор балансировки видел вдвое меньше работы
            // разведки, чем её было. Те же грабли, что с COLONIZED: счётчик молчит не
            // потому, что механика спит, а потому, что запись стоит не там.
            activity.record(context.game().getId(), owner.getId(), EmpireActivityService.ESPIONAGE);
        }
    }

    /**
     * На кого свалить операцию: знакомая с целью империя, не сам вор и не цель, а при краже — ещё и не знающая
     * украденного (иначе подстава не сходится). Из годных — жребием хода; пусто — подставить некого.
     */
    private PlayerEntity scapegoat(TurnContext context, PlayerEntity owner, PlayerEntity target, String stolen,
                                   java.util.Random random) {
        Set<UUID> contacts = diplomacyService.contacts(target.getId());
        List<PlayerEntity> candidates = context.players().stream()
                .filter(player -> contacts.contains(player.getId()))
                .filter(player -> !player.getId().equals(owner.getId()) && !player.getId().equals(target.getId()))
                .filter(player -> stolen == null || technologyRepository.findAllByPlayerIdIn(List.of(player.getId()))
                        .stream().noneMatch(tech -> stolen.equals(tech.getOptionCode())))
                .sorted(Comparator.comparing(PlayerEntity::getName))
                .toList();
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    /**
     * Кража технологии: берётся та, которую соперник изучил, а империя — ещё нет.
     * Крадут самую раннюю по уровню: агент выносит то, что лежит ближе.
     *
     * @return код украденного; пусто — красть нечего
     */
    private String stealTechnology(TurnContext context, PlayerEntity owner, PlayerEntity target) {
        Integer turn = context.turn();
        Set<String> known = technologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(owner.getId()).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .collect(Collectors.toSet());

        // ПОРЯДОК ЗДЕСЬ РЕШАЕТ, ЧТО УКРАДУТ: берётся первая из списка. Сортировка по одному
        // уровню его не задаёт — у игрока бывает НЕСКОЛЬКО технологий одного уровня одного
        // раздела (изобретательная раса забирает уровень целиком, обмен и кража приносят
        // чужие), и среди них порядок доставался базе, то есть случайным идентификаторам
        // строк. Две одинаковые партии крали РАЗНОЕ и дальше расходились целиком: официальная
        // проверка повторимости ловила это на 235-м ходу разницей в одну технологию.
        // Ключ полный и игровой: уровень, потом раздел, потом код самой технологии.
        List<PlayerTechnologyEntity> stealable = technologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(target.getId()).stream()
                .filter(technology -> !known.contains(technology.getOptionCode()))
                .sorted(Comparator.comparing(PlayerTechnologyEntity::getLevelOrder)
                        .thenComparing(PlayerTechnologyEntity::getCategoryCode)
                        .thenComparing(PlayerTechnologyEntity::getOptionCode))
                .toList();
        if (stealable.isEmpty()) {
            return null;
        }

        PlayerTechnologyEntity source = stealable.getFirst();
        PlayerTechnologyEntity stolen = new PlayerTechnologyEntity();
        stolen.setPlayerId(owner.getId());
        stolen.setCategoryCode(source.getCategoryCode());
        stolen.setLevelOrder(source.getLevelOrder());
        stolen.setOptionCode(source.getOptionCode());
        stolen.setAcquiredTurn(turn);
        technologyRepository.save(stolen);

        // Ссылкой, а не кодом: в отчёте стояло «технологию colony-ship» — код, годный
        // для базы и негодный для чтения (п. 3.5).
        context.report().add(owner.getId(), "ESPIONAGE",
                new MessageKey("turn.espionage.stole", target.getName(),
                        CatalogTexts.tech(source.getOptionCode())));
        context.report().add(target.getId(), "ESPIONAGE",
                new MessageKey("turn.espionage.stolenFromYou",
                        CatalogTexts.tech(source.getOptionCode())));
        log.info("Шпион игрока {} украл у {} технологию {} на ходу {}",
                owner.getName(), target.getName(), source.getOptionCode(), turn);
        return source.getOptionCode();
    }

    /**
     * Саботаж: срывается стройка одной из колоний соперника — вложенные единицы
     * производства пропадают. Выбирается колония, вложившая больше всех: агент бьёт
     * туда, где потеря заметнее.
     */
    private Boolean sabotage(TurnContext context, PlayerEntity target) {
        List<PlanetEntity> colonies = context.coloniesOf(target.getId()).stream()
                .filter(planet -> planet.getProjectPoints() > 0)
                // При РАВНЫХ вложениях выбор должен быть определённым: без второго ключа
                // он достаётся порядку, в котором колонии пришли в ход, — а тот выведен из
                // названий и повторяется, но полагаться на это молча нельзя. Название и
                // есть ключ (см. GameOrder).
                .sorted(Comparator.comparing(PlanetEntity::getProjectPoints).reversed()
                        .thenComparing(PlanetEntity::getName))
                .toList();
        if (colonies.isEmpty()) {
            return Boolean.FALSE;
        }

        PlanetEntity colony = colonies.getFirst();
        Integer lost = colony.getProjectPoints();
        log.info("Шпион сорвал стройку колонии {}: пропало {} единиц производства",
                colony.getName(), lost);
        colony.setProjectPoints(0);
        planetRepository.save(colony);

        context.report().add(target.getId(), "ESPIONAGE",
                new MessageKey("turn.espionage.sabotage", colony.getName(), lost),
                context.systemOf(colony), colony.getId());
        return Boolean.TRUE;
    }

    /** Имя империи для журнала: пойманный агент мог не знать, кто именно его взял. */
    private String name(PlayerEntity player) {
        return player == null ? "соперника" : player.getName();
    }

    /**
     * Шпионы, пополняющие общий запас очков: только те, кто просто дома. Агент на
     * контрразведке очков не приносит — он ловит чужих.
     */
    private List<SpyEntity> atHome(List<SpyEntity> spies) {
        return spies.stream()
                .filter(spy -> spy.getMission() == SpyMission.HOME)
                .toList();
    }

    private Map<UUID, PlayerEntity> targetsOf(List<SpyEntity> spies) {
        List<UUID> ids = spies.stream()
                .map(SpyEntity::getTargetPlayerId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return ids.isEmpty()
                ? Map.of()
                : playerRepository.findAllById(ids).stream()
                        .collect(Collectors.toMap(PlayerEntity::getId, Function.identity()));
    }

    /** @param chance удача операции за ход в процентах; пусто — агент дома или ещё не посчитан */
    private SpyDto toDto(SpyEntity spy, Map<UUID, PlayerEntity> targets, Integer chance) {
        PlayerEntity target = spy.getTargetPlayerId() == null ? null : targets.get(spy.getTargetPlayerId());
        return new SpyDto(
                spy.getId(),
                spy.getMission().name(),
                messages.label(spy.getMission()),
                spy.getMission().getCost(),
                chance,
                spy.getTargetPlayerId(),
                target == null ? null : target.getName(),
                spy.getCreatedTurn());
    }
}
