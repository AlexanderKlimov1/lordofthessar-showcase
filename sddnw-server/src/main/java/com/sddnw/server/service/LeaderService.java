package com.sddnw.server.service;

import com.sddnw.server.domain.Leader;
import com.sddnw.server.domain.RaceEffects;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerLeaderEntity;
import com.sddnw.server.domain.enums.LeaderKind;
import com.sddnw.server.domain.enums.LeaderState;
import com.sddnw.server.dto.LeaderDto;
import com.sddnw.server.dto.LeaderSkillDto;
import com.sddnw.server.dto.LeadersDto;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.PlayerLeaderRepository;
import com.sddnw.server.repository.PlayerRepository;
import com.sddnw.server.repository.StarSystemRepository;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.NotFoundException;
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

/**
 * Лидеры империи — п. 6.
 * <p>
 * <b>Лидер — это наёмник.</b> Он сам предлагает службу, ждёт решения тридцать ходов и
 * уходит, если ответа нет; отказ его не прогоняет — предложение живёт свой срок целиком
 * (решение хозяина проекта 07.12.2026). За наём берёт разовую плату, за службу —
 * жалованье каждый ход.
 * Нанятый растёт в звании (очко опыта за ход) и с каждым званием работает лучше. Всё это
 * — правила оригинала; числа лежат в {@link LeaderRules}, состав лидеров — в справочнике
 * {@link LeaderCatalog}.
 * <p>
 * <b>Мест по четыре на каждый род</b>, и заняты они раздельно: полный набор губернаторов
 * не мешает нанять адмирала. Пока все места рода заняты, новые лидеры этого рода не
 * приходят вовсе — как в MOO II, где это и есть повод уволить слабого.
 * <p>
 * <b>Раса решает, кто приходит</b> (п. 7): отталкивающей реже и дороже, обаятельной чаще
 * и вдвое дешевле, и дипломатов с торговцами отталкивающей не предлагают вовсе — ей
 * нечего с ними делать.
 * <p>
 * <b>Прибавки считает соседняя служба</b> — {@link LeaderBonusService}: её спрашивают
 * колонии, флот и исследования, а наём тянет за собой исследования (лидер приносит
 * технологии), и в одном классе это замкнулось бы в кольцо зависимостей.
 */
@Service
public class LeaderService {

    private static final Logger log = LoggerFactory.getLogger(LeaderService.class);

    private final Messages messages;
    private final LeaderCatalog catalog;
    private final EmpireActivityService activity;
    private final LeaderRules rules;
    private final PlayerLeaderRepository leaders;
    private final PlayerRepository playerRepository;
    private final StarSystemRepository systems;
    private final FleetRepository fleets;
    private final RaceService raceService;
    private final ResearchService researchService;
    /**
     * Множители зерна партии — п. 6, п. 15: у каждой случайности игры свой набор, иначе
     * жребий лидеров шёл бы в ногу с жребием исследований и событий галактики.
     */
    private static final long SEED_TURN = 137L;
    private static final long SEED_SLOT = 19L;
    private static final long SEED_HIRE = 7919L;

    public LeaderService(Messages messages,
                         LeaderCatalog catalog,
                         LeaderRules rules,
                         PlayerLeaderRepository leaders,
                         PlayerRepository playerRepository,
                         StarSystemRepository systems,
                         FleetRepository fleets,
                         RaceService raceService,
                         ResearchService researchService,
                         EmpireActivityService activity) {
        this.messages = messages;
        this.catalog = catalog;
        this.activity = activity;
        this.rules = rules;
        this.leaders = leaders;
        this.playerRepository = playerRepository;
        this.systems = systems;
        this.fleets = fleets;
        this.raceService = raceService;
        this.researchService = researchService;
    }

    /** Всё, что игрок знает о своих лидерах: предложения и служащие. */
    @Transactional(readOnly = true)
    public List<PlayerLeaderEntity> of(PlayerEntity player) {
        return leaders.findAllByPlayerId(player.getId()).stream()
                // Отказанные и погибшие в бою (п. 6) игроку не показываются.
                .filter(row -> row.getState() == LeaderState.OFFERED || row.getState() == LeaderState.HIRED)
                .sorted(Comparator.comparing(PlayerLeaderEntity::getState)
                        .thenComparing(PlayerLeaderEntity::getOfferedTurn))
                .toList();
    }

    /**
     * Лидеры сразу нескольких империй — одной выборкой на партию.
     * <p>
     * Нужно фазе ИИ: своих офицеров нанимают и соседи, а запрос «на игрока» изнутри
     * посчитанного хода заставляет Hibernate сбрасывать в базу всё, что ход успел
     * изменить (см. «Грабли» в правилах проекта). Отказавшие в выборку не идут: их не наймёшь.
     *
     * @return игрок → его лидеры; у кого лидеров нет, того в карте нет вовсе
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<PlayerLeaderEntity>> ofAll(List<UUID> playerIds) {
        if (playerIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<PlayerLeaderEntity>> byPlayer = new HashMap<>();
        for (PlayerLeaderEntity row : ordered(leaders.findAllByPlayerIdIn(playerIds))) {
            if (row.getState() == LeaderState.OFFERED || row.getState() == LeaderState.HIRED) {
                byPlayer.computeIfAbsent(row.getPlayerId(), id -> new ArrayList<>()).add(row);
            }
        }
        return byPlayer;
    }

    /**
     * Чистое жалованье империи за ход, единицы кредитов (п. 6): сумма плат служащим минус
     * «Богачи», приносящие казне. Единая формула для экрана лидеров, казны на карте и бюджета
     * «Инфо» — счёт жалованья живёт здесь, чтобы копии не разъехались. Пустых строк можно
     * не бояться: предложения жалованья не берут.
     */
    public Integer salaryOf(List<PlayerLeaderEntity> rows) {
        int salary = 0;
        for (PlayerLeaderEntity row : rows) {
            if (row.getState() != LeaderState.HIRED) {
                continue;
            }
            salary += row.getSalary();
            if (Boolean.TRUE.equals(catalog.require(row.getLeaderCode()).has("MEGAWEALTH"))) {
                salary -= LeaderRules.MEGAWEALTH_CREDITS;
            }
        }
        return salary;
    }

    /**
     * Экран лидеров целиком — п. 6: предложения, служащие и занятые места.
     * <p>
     * Сила способностей приходит уже пересчитанной под нынешнее звание: экрану незачем
     * повторять формулу роста, а разъехаться с сервером она не должна.
     */
    @Transactional(readOnly = true)
    public LeadersDto state(PlayerEntity player, Integer turn) {
        List<PlayerLeaderEntity> own = of(player);
        Map<UUID, String> systemNames = new HashMap<>();
        own.stream()
                .map(PlayerLeaderEntity::getStarSystemId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .forEach(id -> systems.findById(id)
                        .ifPresent(system -> systemNames.put(id, system.getName())));

        List<LeaderDto> offers = new ArrayList<>();
        List<LeaderDto> colony = new ArrayList<>();
        List<LeaderDto> ship = new ArrayList<>();
        for (PlayerLeaderEntity row : own) {
            LeaderDto dto = toDto(row, systemNames);
            if (row.getState() == LeaderState.OFFERED) {
                offers.add(dto);
                continue;
            }
            if (row.getKind() == LeaderKind.COLONY) {
                colony.add(dto);
            } else {
                ship.add(dto);
            }
        }

        return new LeadersDto(offers, colony, ship,
                LeaderRules.SLOTS_PER_KIND, LeaderRules.SLOTS_PER_KIND,
                // Жалованье — той же формулой, что и казна на карте: одна правда (21.12.2026).
                salaryOf(own), player.getCredits());
    }

    /** Население своих колоний системы — мерило губернатора (пункт 140). */
    private Integer systemPopulation(UUID playerId, UUID systemId) {
        return systems.findById(systemId)
                .map(system -> system.getPlanets().stream()
                        .filter(planet -> playerId.equals(planet.getOwnerPlayerId()))
                        .mapToInt(planet -> planet.getPopulation() == null ? 0 : planet.getPopulation())
                        .sum())
                .orElse(0);
    }

    /** Строка службы в вид для экрана: справочник плюс состояние из базы. */
    private LeaderDto toDto(PlayerLeaderEntity row, Map<UUID, String> systemNames) {
        Leader leader = catalog.require(row.getLeaderCode());
        Integer rankIndex = catalog.rankIndex(leader.kind(), row.getExperience());
        Integer startIndex = catalog.rankIndex(leader.kind(), leader.startExperience());

        List<LeaderSkillDto> skills = leader.skills().stream().map(skill -> {
            LeaderCatalog.Ability ability = catalog.ability(skill.ability());
            return new LeaderSkillDto(
                    skill.ability(),
                    ability == null ? skill.ability() : ability.name(),
                    ability == null ? "GENERAL" : ability.kind(),
                    ability == null ? "POINTS" : ability.unit(),
                    rules.skillValue(skill, rankIndex, startIndex),
                    skill.perLevel(),
                    ability == null ? "ALWAYS" : ability.works(),
                    ability == null ? null : ability.description(),
                    ability == null ? null : ability.note());
        }).toList();

        return new LeaderDto(
                row.getId(),
                leader.code(),
                leader.name(),
                leader.title(),
                leader.kind().name(),
                messages.label(leader.kind()),
                leader.raceCode(),
                row.getState().name(),
                messages.label(row.getState()),
                catalog.rank(leader.kind(), row.getExperience()).title(),
                row.getExperience(),
                row.getHireCost(),
                row.getSalary(),
                skills,
                leader.techs(),
                row.getOfferedTurn(),
                row.getOfferedTurn() + LeaderRules.OFFER_LIFETIME_TURNS,
                row.getStarSystemId(),
                systemNames.get(row.getStarSystemId()),
                row.getFleetId(),
                row.getArrivesTurn(),
                row.getBattlesWon(),
                row.getBattlesLost(),
                row.getStarSystemId() == null ? null : row.getTermStartTurn(),
                row.getStarSystemId() == null || row.getTermStartPopulation() == null ? null
                        : systemPopulation(row.getPlayerId(), row.getStarSystemId()) - row.getTermStartPopulation());
    }

    /**
     * Нанять лидера — п. 6.
     * <p>
     * Плата разовая и списывается сразу; технологии, которые лидер приносит с собой,
     * достаются империи тут же, до всякого назначения, — как в оригинале.
     */
    @Transactional
    public PlayerLeaderEntity hire(PlayerEntity player, UUID leaderRowId, Integer turn) {
        return hire(player, leaderRowId, turn, null);
    }

    /**
     * Тот же наём, но с зерном партии — п. 6: технологию лидера, который приносит одну из
     * нескольких, выбирает жребий, и в прогонах балансировки он должен повторяться.
     * Зерно {@code null} значит «неоткуда взять» (действие игрока через контроллер) — тогда
     * жребий свой у каждого вызова, как и было.
     */
    @Transactional
    public PlayerLeaderEntity hire(PlayerEntity player, UUID leaderRowId, Integer turn, Long seed) {
        PlayerLeaderEntity row = require(player, leaderRowId);
        if (row.getState() != LeaderState.OFFERED) {
            throw new ConflictException("leader.notOffering");
        }
        Leader leader = catalog.require(row.getLeaderCode());
        if (hiredOf(player.getId(), row.getKind()).size() >= LeaderRules.SLOTS_PER_KIND) {
            throw new ConflictException("leader.noSlots", LeaderRules.SLOTS_PER_KIND);
        }
        if (player.getCredits() < row.getHireCost()) {
            throw new ConflictException("leader.hireNoCredits", row.getHireCost(), player.getCredits());
        }

        player.setCredits(player.getCredits() - row.getHireCost());
        /*
          ИГРОКА НАДО СОХРАНИТЬ ЯВНО, и это не перестраховка. Сюда он приходит из
          `GameAccess`, то есть вычитан ВНЕ этой транзакции и в ней отсоединён: правка его
          полей сама в базу не уходит. Без этой строки наём «удавался» даром — лидер
          нанимался, а казна оставалась прежней (замер: две платы по 125 и 175 кредитов, а
          в казне те же 309). У империи ИИ такого не было: она нанимает изнутри
          посчитанного хода, где игрок управляется контекстом, — и платила честно, то есть
          человек получал лидеров даром, а сосед за деньги.

          Тот же приём, что у выкупа стройки (`ColonyService.buyProject`): правку казны
          сопровождает `playerRepository.save`.
        */
        playerRepository.save(player);
        row.setState(LeaderState.HIRED);
        row.setHiredTurn(turn);
        grantTechs(player, leader, turn, seed);
        activity.record(player.getGame().getId(), player.getId(), EmpireActivityService.LEADER);
        log.info("Игрок {} нанял лидера {} за {} кр.",
                player.getName(), leader.logName(), row.getHireCost());
        return leaders.save(row);
    }

    /**
     * Уволить служащего — п. 6: освобождает место рода и перестаёт получать жалованье.
     * <p>
     * ПРЕДЛОЖЕНИЕ ОТКАЗОМ НЕ ПРОГОНЯЕТСЯ (решение хозяина проекта 07.12.2026): лидер,
     * на которого махнули рукой, всё равно ждёт в окне «Лидеры» до конца своего срока
     * ({@link LeaderRules#OFFER_LIFETIME_TURNS}) — как в MOO II, где «отказ» значит
     * «не сейчас». Раньше отказ убивал предложение на месте, и передумавший игрок
     * лидера больше не находил. Ошибки нет и ради старых клиентов: у тех кнопка
     * «отказать» ещё зовёт этот адрес, и злиться тут нечему.
     */
    @Transactional
    public PlayerLeaderEntity dismiss(PlayerEntity player, UUID leaderRowId) {
        PlayerLeaderEntity row = require(player, leaderRowId);
        if (row.getState() != LeaderState.HIRED) {
            return row;
        }
        row.setState(LeaderState.DISMISSED);
        row.setStarSystemId(null);
        row.setFleetId(null);
        row.setArrivesTurn(null);
        return leaders.save(row);
    }

    /**
     * Назначить лидера — колониального в систему, корабельного во флот (п. 6).
     * <p>
     * До места лидер добирается пять ходов, и до прибытия его способности не работают —
     * кроме тех, что в оригинале работают всегда (они помечены в справочнике
     * {@code works: ALWAYS}). В систему, где стоит офицерский резерв — родную, — он
     * попадает сразу.
     * <p>
     * В системе может служить только один колониальный лидер: назначенный туда, где уже
     * есть свой, отправляет прежнего обратно в резерв, как в оригинале.
     */
    @Transactional
    public PlayerLeaderEntity assign(PlayerEntity player, UUID leaderRowId,
                                     UUID targetId, Integer turn, UUID homeSystemId) {
        PlayerLeaderEntity row = require(player, leaderRowId);
        if (row.getState() != LeaderState.HIRED) {
            throw new ConflictException("leader.hiredOnly");
        }

        if (targetId == null) {
            row.setStarSystemId(null);
            row.setFleetId(null);
            row.setArrivesTurn(null);
            return leaders.save(row);
        }

        if (row.getKind() == LeaderKind.COLONY) {
            systems.findById(targetId).orElseThrow(
                    () -> new NotFoundException("system.notFound", targetId));
            leaders.findAllByPlayerId(player.getId()).stream()
                    .filter(other -> other.getKind() == LeaderKind.COLONY)
                    .filter(other -> targetId.equals(other.getStarSystemId()))
                    .filter(other -> !other.getId().equals(row.getId()))
                    .forEach(other -> {
                        other.setStarSystemId(null);
                        other.setArrivesTurn(null);
                        leaders.save(other);
                    });
            row.setStarSystemId(targetId);
            row.setFleetId(null);
            // Срок губернатора — с этого хода (пункт 140): рост системы считается от него.
            row.setTermStartTurn(turn);
            row.setTermStartPopulation(systemPopulation(player.getId(), targetId));
        } else {
            fleets.findById(targetId).orElseThrow(
                    () -> new NotFoundException("fleet.notFound", targetId));
            row.setFleetId(targetId);
            row.setStarSystemId(null);
        }

        Boolean instant = targetId.equals(homeSystemId);
        row.setArrivesTurn(Boolean.TRUE.equals(instant) ? turn : turn + LeaderRules.TRAVEL_TURNS);
        return leaders.save(row);
    }

    /**
     * Ход лидеров: опыт, жалованье, новые предложения и уход тех, кого не наняли.
     * <p>
     * Зовётся фазой конца хода одним вызовом на партию: лидеры всех игроков читаются
     * одной выборкой — запрос «на игрока» внутри посчитанного хода стоит дороже, чем
     * кажется (см. «Грабли» в правилах проекта).
     *
     * @param incomes доход колоний каждого игрока за ход — по нему решается, кого предлагать
     *                ({@link LeaderRules#affordable})
     * @return сколько кредитов каждый игрок потратил на жалованье (минус) или получил
     *         от «Богачей» (плюс)
     */
    @Transactional
    public Map<UUID, Integer> advance(List<PlayerEntity> players, Integer turn,
                                      Map<UUID, RaceEffects> races, Long seed,
                                      java.util.Set<UUID> withoutCapitol,
                                      List<PlayerLeaderEntity> offered,
                                      Map<UUID, Integer> incomes) {
        List<UUID> playerIds = players.stream().map(PlayerEntity::getId).toList();
        List<PlayerLeaderEntity> all = ordered(leaders.findAllByPlayerIdIn(playerIds));
        Map<UUID, List<PlayerLeaderEntity>> byPlayer = new HashMap<>();
        all.forEach(row -> byPlayer.computeIfAbsent(row.getPlayerId(), id -> new ArrayList<>()).add(row));

        Map<UUID, Integer> money = new HashMap<>();
        for (PlayerEntity player : players) {
            // Список свой, изменяемый: у игрока без лидеров карта отдавала неизменяемый
            // List.of(), и первое же предложение роняло весь ход UnsupportedOperationException.
            List<PlayerLeaderEntity> own = new ArrayList<>(
                    byPlayer.getOrDefault(player.getId(), List.of()));
            RaceEffects race = races.get(player.getId());
            int balance = 0;

            for (PlayerLeaderEntity row : own) {
                if (row.getState() == LeaderState.OFFERED
                        && turn - row.getOfferedTurn() >= LeaderRules.OFFER_LIFETIME_TURNS) {
                    // Предложение прождало свой срок (тридцать ходов от появления, отказ
                    // срок не сокращает) и уходит: лидер предложит службу кому-то другому,
                    // а к этому игроку может вернуться позже.
                    row.setState(LeaderState.DISMISSED);
                    continue;
                }
                if (row.getState() != LeaderState.HIRED) {
                    continue;
                }
                row.setExperience(row.getExperience() + LeaderRules.EXPERIENCE_PER_TURN);
                Leader leader = catalog.require(row.getLeaderCode());
                balance += Boolean.TRUE.equals(leader.has("MEGAWEALTH"))
                        ? LeaderRules.MEGAWEALTH_CREDITS
                        : -row.getSalary();
            }

            // Жребий выводится из зерна партии, хода и места игрока: та же партия с тем
             // же зерном должна давать тех же лидеров — иначе парные прогоны балансировки
             // сравнивают не расы, а разную удачу (balance-metrics-works.txt, этап 0).
            Random random = new Random(seed * SEED_TURN + turn * SEED_SLOT + player.getSlot());
            // Без столицы предложений нет — п. 10.1: лидеры ждут в её покоях.
            if (!withoutCapitol.contains(player.getId())) {
                Integer income = incomes.getOrDefault(player.getId(), 0) + balance;
                offer(player, own, turn, race, random, income).ifPresent(fresh -> {
                    own.add(fresh);
                    // Новое предложение — окном у игрока, как в оригинале (22.10.2026): его называет фаза лидеров.
                    offered.add(fresh);
                });
            }
            money.put(player.getId(), balance);
        }

        leaders.saveAll(all);
        return money;
    }

    /**
     * Новое предложение службы, если сегодня повезло и место есть.
     * <p>
     * Порядок правил тот же, что в оригинале: пока все места рода заняты, лидеры этого
     * рода не приходят; появляются они примерно в порядке званий; отталкивающей расе реже
     * и без дипломатов, обаятельной чаще. Уже предложенного или служащего не предлагают
     * второй раз, а отказанный может прийти снова. Отступление — приходит только тот, на кого игрок наберёт
     * ({@link LeaderRules#affordable}).
     */
    private java.util.Optional<PlayerLeaderEntity> offer(PlayerEntity player,
                                                         List<PlayerLeaderEntity> own,
                                                         Integer turn,
                                                         RaceEffects race,
                                                         Random random,
                                                         Integer income) {
        Boolean repulsive = race != null && Boolean.TRUE.equals(race.repulsive());
        Boolean charismatic = race != null && Boolean.TRUE.equals(race.charismatic());
        if (random.nextInt(100) >= rules.offerChancePercent(repulsive, charismatic)) {
            return java.util.Optional.empty();
        }

        List<String> busy = own.stream()
                .filter(row -> row.getState() != LeaderState.DISMISSED)
                .map(PlayerLeaderEntity::getLeaderCode)
                .toList();
        List<Leader> candidates = catalog.all().stream()
                .filter(leader -> !busy.contains(leader.code()))
                .filter(leader -> Boolean.TRUE.equals(rules.dueByTurn(leader, turn)))
                .filter(leader -> Boolean.TRUE.equals(rules.suitable(leader, repulsive)))
                .filter(leader -> hired(own, leader.kind()) < LeaderRules.SLOTS_PER_KIND)
                .filter(leader -> offered(own, leader.kind()) == 0)
                .filter(leader -> Boolean.TRUE.equals(rules.affordable(cost(leader, own, repulsive, charismatic),
                        player.getCredits(), income)))
                .toList();
        if (candidates.isEmpty()) {
            return java.util.Optional.empty();
        }

        Leader leader = candidates.get(random.nextInt(candidates.size()));
        PlayerLeaderEntity row = new PlayerLeaderEntity();
        row.setPlayerId(player.getId());
        row.setLeaderCode(leader.code());
        row.setKind(leader.kind());
        row.setState(LeaderState.OFFERED);
        row.setExperience(leader.startExperience());
        row.setOfferedTurn(turn);
        Integer cost = cost(leader, own, repulsive, charismatic);
        row.setHireCost(cost);
        row.setSalary(rules.salary(leader, cost));
        log.debug("Игроку {} предлагает службу {} за {} кр.",
                player.getName(), leader.logName(), cost);
        return java.util.Optional.of(leaders.save(row));
    }

    /** Цена найма лидера, только что пришедшего с начальным опытом. */
    private Integer cost(Leader leader, List<PlayerLeaderEntity> own, Boolean repulsive, Boolean charismatic) {
        return rules.hireCost(leader, catalog.rankIndex(leader.kind(), leader.startExperience()),
                famousDiscount(own), repulsive, charismatic, techLevelCosts(leader));
    }

    /** Справочник технологий — цена приданого лидера по цене технологии в очках (25.10.2026). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ResearchCatalog researchCatalog;

    /** Цена в очках исследований каждой технологии, которую лидер приносит; неизвестная — пропускается. */
    private List<Integer> techLevelCosts(Leader leader) {
        if (researchCatalog == null || leader.techs().isEmpty()) {
            return List.of();
        }
        Map<String, ResearchCatalog.TechnologyPlace> places = researchCatalog.places();
        List<Integer> costs = new ArrayList<>();
        for (String code : leader.techs()) {
            ResearchCatalog.TechnologyPlace place = places.get(code);
            if (place != null) {
                costs.add(place.levelCost());
            }
        }
        return costs;
    }

    /**
     * Скидка сильнейшей «Знаменитости» на службе — в кредитах.
     * <p>
     * Правило оригинала: из нескольких знаменитостей считается только самая громкая, а не
     * их сумма.
     */
    private Integer famousDiscount(List<PlayerLeaderEntity> own) {
        return own.stream()
                .filter(row -> row.getState() == LeaderState.HIRED)
                .mapToInt(row -> {
                    Leader leader = catalog.require(row.getLeaderCode());
                    return leader.skillsByAbility().containsKey("FAMOUS")
                            ? rules.skillValue(leader.skillsByAbility().get("FAMOUS"),
                            catalog.rankIndex(leader.kind(), row.getExperience()),
                            catalog.rankIndex(leader.kind(), leader.startExperience()))
                            : 0;
                })
                .max()
                .orElse(0);
    }

    /**
     * Строки лидеров в порядке, выведенном из зерна партии, — этап 0 балансировки.
     * <p>
     * По этим спискам империя ИИ решает, кого отпустить и кого нанять, и решает через
     * {@code max(...)}, который при равных берёт ПЕРВОГО встреченного. Выборка порядка не
     * задаёт, а ход лидера и его код взяты из партии и справочника — они повторимы.
     */
    private List<PlayerLeaderEntity> ordered(List<PlayerLeaderEntity> rows) {
        return rows.stream()
                .sorted(Comparator.comparing(PlayerLeaderEntity::getOfferedTurn)
                        .thenComparing(PlayerLeaderEntity::getLeaderCode))
                .toList();
    }

    private List<PlayerLeaderEntity> hiredOf(UUID playerId, LeaderKind kind) {
        return leaders.findAllByPlayerId(playerId).stream()
                .filter(row -> row.getState() == LeaderState.HIRED && row.getKind() == kind)
                .toList();
    }

    private int hired(List<PlayerLeaderEntity> own, LeaderKind kind) {
        return (int) own.stream()
                .filter(row -> row.getState() == LeaderState.HIRED && row.getKind() == kind)
                .count();
    }

    private int offered(List<PlayerLeaderEntity> own, LeaderKind kind) {
        return (int) own.stream()
                .filter(row -> row.getState() == LeaderState.OFFERED && row.getKind() == kind)
                .count();
    }

    /**
     * Технологии, которые лидер приносит с собой. Неизвестные дереву коды пропускаются:
     * справочник лидеров живёт своей жизнью, и правка дерева не должна ронять наём.
     */
    private void grantTechs(PlayerEntity player, Leader leader, Integer turn, Long seed) {
        if (leader.techs().isEmpty()) {
            return;
        }
        Random random = seed == null
                ? new Random()
                : new Random(seed * SEED_HIRE + turn * SEED_SLOT + leader.code().hashCode());
        List<String> given = Boolean.TRUE.equals(leader.techsRandomOne())
                ? List.of(leader.techs().get(random.nextInt(leader.techs().size())))
                : leader.techs();
        researchService.grantByCode(player, given, turn);
    }

    private PlayerLeaderEntity require(PlayerEntity player, UUID leaderRowId) {
        PlayerLeaderEntity row = leaders.findById(leaderRowId)
                .orElseThrow(() -> new NotFoundException("leader.notFound", leaderRowId));
        if (!row.getPlayerId().equals(player.getId())) {
            throw new NotFoundException("leader.notFound", leaderRowId);
        }
        return row;
    }

}
