package com.sddnw.server.service;

import com.sddnw.server.domain.PopulationJobs;
import com.sddnw.server.domain.ShipComponent;
import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.enums.ColonistJob;
import com.sddnw.server.domain.enums.ShipComponentSlot;
import com.sddnw.server.domain.enums.ShipEffectType;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerTechnologyEntity;
import com.sddnw.server.domain.entity.PopulationTransferEntity;
import com.sddnw.server.repository.PlanetRepository;
import com.sddnw.server.repository.PopulationTransferRepository;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.ForbiddenException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Перевозка жителей между колониями — п. 4.1.1.
 * <p>
 * <b>Внутри своей системы жителей перевозят без грузовиков, и переходят они сразу</b> —
 * правило оригинала: «population transfers do not need Freighters and take effect
 * immediately if within the same system» (StrategyWiki, Growing your population).
 * Грузовики нужны там, где начинается перелёт между звёздами.
 * <p>
 * <b>Между системами грузовой флот резервируется из расчёта один грузовик на единицу
 * населения.</b> Пока рейс в пути, эти грузовики заняты им и еду не возят: у империи их
 * столько, сколько она построила, и делить один грузовик между рейсом и подвозом нельзя.
 * <p>
 * <b>Рейс идёт по расстоянию и скорости двигателей империи</b> (п. 17, 21.12.2026) — той
 * же механикой, что перелёты флотов: {@code FlightRules.travelTurns} от лучшего
 * доступного привода, звёздные врата сводят путь к ходу, прыжковые прибавляют парсеки.
 * Жители садятся на корабли сразу — колония-отправитель теряет их в тот же момент, — а
 * сходят на планету концом хода ПРИБЫТИЯ ({@code TransferPhase}); до того грузовики
 * заняты, и еду рейс не возит.
 * <p>
 * Если на планете назначения не хватило места, сходят те, кто помещается, а остальные
 * остаются на борту и ждут следующего хода — вместе со своими грузовиками. Так населению
 * некуда пропасть: жители либо в колонии, либо в рейсе.
 */
@Service
public class PopulationTransferService {

    private static final Logger log = LoggerFactory.getLogger(PopulationTransferService.class);

    private final PopulationTransferRepository transferRepository;
    private final PlanetRepository planetRepository;
    private final ColonyService colonyService;
    private final PopulationCalculator populationCalculator;
    private final PlayerEventService playerEvents;
    private final com.sddnw.server.repository.PlayerTechnologyRepository playerTechnologyRepository;
    private final ShipCatalog shipCatalog;
    private final FlightRules flightRules;

    public PopulationTransferService(PopulationTransferRepository transferRepository,
                                     PlanetRepository planetRepository,
                                     ColonyService colonyService,
                                     PopulationCalculator populationCalculator,
                                     PlayerEventService playerEvents,
                                     com.sddnw.server.repository.PlayerTechnologyRepository playerTechnologyRepository,
                                     ShipCatalog shipCatalog,
                                     FlightRules flightRules) {
        this.transferRepository = transferRepository;
        this.planetRepository = planetRepository;
        this.colonyService = colonyService;
        this.populationCalculator = populationCalculator;
        this.playerEvents = playerEvents;
        this.playerTechnologyRepository = playerTechnologyRepository;
        this.shipCatalog = shipCatalog;
        this.flightRules = flightRules;
    }

    /**
     * Отправляет жителей в другую свою колонию — п. 4.1.1.
     * <p>
     * Жители садятся на корабли сразу: колония-отправитель теряет их в этот же ход, а
     * грузовики уходят в резерв до конца рейса.
     *
     * @return колония-отправитель после посадки жителей
     */
    @Transactional
    public PlanetEntity send(GameEntity game, PlayerEntity player, UUID fromPlanetId,
                             UUID targetPlanetId, Integer population,
                             ColonistJob job, ColonistJob landingJob) {
        PlanetEntity from = planetRepository.findById(fromPlanetId)
                .orElseThrow(() -> new NotFoundException("planet.notFound", fromPlanetId));
        if (!player.getId().equals(from.getOwnerPlayerId())) {
            throw new ForbiddenException("colony.notYours", from.getName());
        }

        PlanetEntity target = planetRepository.findById(targetPlanetId)
                .orElseThrow(() -> new NotFoundException("planet.notFound", targetPlanetId));
        if (!player.getId().equals(target.getOwnerPlayerId())) {
            throw new ConflictException("transfer.ownColonyOnly");
        }
        if (from.getId().equals(target.getId())) {
            throw new ConflictException("transfer.sameColony");
        }

        if (population <= 0 || population >= from.getPopulation()) {
            throw new ConflictException("transfer.range", (from.getPopulation() - 1));
        }

        /*
          Внутри своей системы жителей перевозят без грузовиков, и переходят они сразу —
          п. 4.1.1. Правило оригинала: «population transfers do not need Freighters and
          take effect immediately if within the same system» (StrategyWiki, Growing your
          population); грузовики и время в пути начинаются там, где начинается перелёт
          между звёздами. Соседняя планета той же системы — не перелёт, и держать ради
          неё грузовой флот незачем.
         */
        if (from.getStarSystem().getId().equals(target.getStarSystem().getId())) {
            return moveWithinSystem(from, target, population, job, landingJob);
        }

        Integer free = freeFreighters(player);
        Integer needed = populationCalculator.freightersForTransfer(population);
        if (needed > free) {
            throw new ConflictException("transfer.noFreighters", needed, free);
        }

        depart(from, population, job);
        planetRepository.save(from);

        PopulationTransferEntity transfer = new PopulationTransferEntity();
        transfer.setGameId(game.getId());
        transfer.setOwnerPlayerId(player.getId());
        transfer.setFromPlanetId(from.getId());
        transfer.setToPlanetId(target.getId());
        transfer.setPopulation(population);
        transfer.setDepartedTurn(game.getTurn());
        // Ход прибытия — по расстоянию и скорости двигателей (п. 17, 21.12.2026): та же
        // механика, что у перелётов флотов, включая врата — звёздные сводят путь к ходу,
        // прыжковые прибавляют парсеки. Одному ходу путь равен концу этого же хода —
        // ближние колонии и прежде принимали жителей сразу, и это не меняется.
        transfer.setArrivalTurn(game.getTurn() + travelTurns(game, player, from, target) - 1);
        transfer.setJob(landingJob);
        transferRepository.save(transfer);

        log.info("Игрок {} отправил {} жителей с {} на {}: занято {} грузовиков, приход концом хода {}",
                player.getName(), population, from.getName(), target.getName(), needed,
                transfer.getArrivalTurn());
        return from;
    }

    /**
     * Сколько ходов идёт рейс жителей (п. 17): от системы к системе — по расстоянию и
     * скорости ЛУЧШЕГО доступного империи привода; грузовики строятся новыми, и новый
     * заказ летит на новейших двигателях. Врата — как флотам: звёздные между своими
     * колониями дают ход, прыжковые +3 парсека на ход.
     */
    private Integer travelTurns(GameEntity game, PlayerEntity player, PlanetEntity from, PlanetEntity target) {
        if (from.getStarSystem() == null || target.getStarSystem() == null) {
            return 1;
        }
        Double distance = flightRules.distanceParsecs(
                from.getStarSystem().getXParsec(), from.getStarSystem().getYParsec(),
                target.getStarSystem().getXParsec(), target.getStarSystem().getYParsec());
        java.util.Set<String> technologies = playerTechnologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(player.getId()).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .collect(java.util.stream.Collectors.toSet());
        return flightRules.travelTurns(distance, freighterSpeed(player.getId()), technologies,
                Boolean.TRUE, Boolean.TRUE);
    }

    /**
     * Скорость грузовика — парсеки за ход: лучший привод, доступный империи по её
     * технологиям (п. 17). Привод без требования технологии доступен с начала партии.
     */
    private Integer freighterSpeed(UUID playerId) {
        java.util.Set<String> technologies = playerTechnologyRepository
                .findAllByPlayerIdOrderByCategoryCodeAscLevelOrderAsc(playerId).stream()
                .map(PlayerTechnologyEntity::getOptionCode)
                .collect(java.util.stream.Collectors.toSet());
        return shipCatalog.components(ShipComponentSlot.ENGINE).stream()
                .filter(component -> component.requiredTechCode() == null
                        || technologies.contains(component.requiredTechCode()))
                .mapToInt(component -> component.amount(ShipEffectType.SPEED))
                .max().orElse(1);
    }

    /**
     * Переселение внутри одной системы — п. 4.1.1: жители переходят сразу.
     * <p>
     * Рейса здесь нет вовсе: ни грузовиков, ни строки перевозки, ни ожидания конца хода.
     * Поэтому и мест на планете назначения спрашиваем сразу — ждать на борту жителям
     * негде, а тихо потерять их нельзя.
     * <p>
     * Занятия пересчитываются у обеих колоний: ушедший житель освобождает работу, а
     * пришедший её занимает, и обе выработки меняются тем же мгновением.
     */
    private PlanetEntity moveWithinSystem(PlanetEntity from, PlanetEntity target, Integer population,
                                          ColonistJob job, ColonistJob landingJob) {
        ColonyService.ColonyContext context = colonyService.context(target);
        Integer capacity = colonyService.maxPopulation(
                target, context.effects(target), context.race(target));
        int room = Math.max(0, capacity - target.getPopulation());
        if (room < population) {
            throw new ConflictException("transfer.noRoom", target.getName(), room);
        }

        depart(from, population, job);
        land(target, population, landingJob, context);
        planetRepository.saveAll(List.of(from, target));

        log.info("Переселение внутри системы: {} жителей с {} на {} без грузовиков",
                population, from.getName(), target.getName());
        return from;
    }

    /**
     * Тот же рейс, но изнутри посчитанного хода — для империи ИИ (журнал, п. 3.102).
     * <p>
     * <b>Зачем свой вход.</b> {@link #send} поднимает обе планеты из базы по
     * идентификаторам и спрашивает занятые грузовики отдельной выборкой. Внутри хода это
     * запрещено: после первой правки каждый запрос заставляет Hibernate сбросить в базу
     * всё, что ход успел изменить (правила проекта, «Запрос в базу изнутри посчитанного хода»).
     * Здесь планеты уже в руках у вызывающего, а грузовики он посчитал сам — больше одного
     * рейса за ход империя ИИ не отправляет, и вычесть занятое можно без базы.
     * <p>
     * <b>Правила при этом те же самые.</b> Ни второго свода, ни поблажек: колонию нельзя
     * оставить без населения, привезти больше, чем поместится, тоже нельзя, а внутри своей
     * системы жители переходят даром и сразу. Проверки стоят здесь же, потому что ИИ
     * обязан спрашивать ЗАРАНЕЕ, а не ловить отказом: отказ прилетел бы изнутри
     * посчитанного хода и уронил бы весь ход — так уже бывало с подчинением телепатами.
     *
     * @return отправлен ли рейс
     */
    public Boolean sendFromTurn(TurnContext context, PlayerEntity player,
                                PlanetEntity from, PlanetEntity target, Integer population) {
        if (population <= 0 || population >= from.getPopulation()) {
            return Boolean.FALSE;
        }
        ColonyService.ColonyContext colonies = context.colonyContext();
        Integer capacity = colonyService.maxPopulation(
                target, colonies.effects(target), colonies.race(target));
        if (capacity - target.getPopulation() < population) {
            return Boolean.FALSE;
        }

        if (from.getStarSystem() != null && target.getStarSystem() != null
                && from.getStarSystem().getId().equals(target.getStarSystem().getId())) {
            from.setPopulation(from.getPopulation() - population);
            from.setJobs(colonyService.jobs(from));
            target.setPopulation(target.getPopulation() + population);
            target.setJobs(colonyService.jobs(target));
            log.debug("ИИ {}: {} жителей с {} на {} внутри системы",
                    player.getName(), population, from.getName(), target.getName());
            return Boolean.TRUE;
        }

        from.setPopulation(from.getPopulation() - population);
        from.setJobs(colonyService.jobs(from));

        PopulationTransferEntity transfer = new PopulationTransferEntity();
        transfer.setGameId(context.game().getId());
        transfer.setOwnerPlayerId(player.getId());
        transfer.setFromPlanetId(from.getId());
        transfer.setToPlanetId(target.getId());
        transfer.setPopulation(population);
        transfer.setDepartedTurn(context.game().getTurn());
        // Срок — тот же, что у людей (п. 17): по расстоянию и двигателям империи ИИ.
        transfer.setArrivalTurn(context.game().getTurn()
                + travelTurns(context.game(), player, from, target) - 1);
        transferRepository.save(transfer);
        log.debug("ИИ {}: {} жителей с {} на {} грузовиками, приход концом хода {}",
                player.getName(), population, from.getName(), target.getName(), transfer.getArrivalTurn());
        return Boolean.TRUE;
    }

    /**
     * Высаживает прибывших — вызывается фазой конца хода.
     * <p>
     * Рейс приходит концом СВОЕГО хода (п. 17): ближним — этот же, дальним — по расстоянию
     * и двигателям. Не поместившиеся остаются на борту вместе со своими грузовиками и ждут
     * следующего хода.
     */
    @Transactional
    public void arrive(TurnContext context) {
        List<PopulationTransferEntity> arriving =
                transferRepository.findAllByGameId(context.game().getId()).stream()
                        // Рейс приходит концом СВОЕГО хода (п. 17): дальним системам идти
                        // дольше одного — по расстоянию и двигателям. Без срока (старые
                        // строки) рейс приходит как прежде, концом текущего.
                        .filter(transfer -> transfer.arrivesBy(context.game().getTurn()))
                        .toList();
        if (arriving.isEmpty()) {
            return;
        }

        // ПОРЯДОК ЗДЕСЬ — ЧАСТЬ ПРАВИЛ: место на планете назначения общее, и первый рейс
        // занимает его первым, а второму остаётся ждать на борту. Выборка порядка не задаёт,
        // поэтому его задаём мы, ключами из зерна партии, — см. GameOrder.transfers.
        Map<UUID, String> planetNames = new HashMap<>();
        Map<UUID, Integer> slots = new HashMap<>();
        context.systems().forEach(system -> system.getPlanets()
                .forEach(planet -> planetNames.put(planet.getId(), planet.getName())));
        context.players().forEach(player -> slots.put(player.getId(), player.getSlot()));
        List<PopulationTransferEntity> transfers = arriving.stream()
                .sorted(GameOrder.transfers(planetNames, slots))
                .toList();

        for (PopulationTransferEntity transfer : transfers) {
            PlanetEntity target = planetRepository.findById(transfer.getToPlanetId()).orElse(null);
            if (target == null || !transfer.getOwnerPlayerId().equals(target.getOwnerPlayerId())) {
                // Колонию назначения потеряли, пока рейс был в пути: жители возвращаются
                // тем же рейсом — иначе они пропали бы вместе с грузовиками.
                returnHome(transfer, context);
                continue;
            }

            Integer capacity = colonyService.maxPopulation(target,
                    context.colonyContext().effects(target), context.colonyContext().race(target));
            int room = Math.max(0, capacity - target.getPopulation());
            int landed = Math.min(room, transfer.getPopulation());
            if (landed > 0) {
                land(target, landed, transfer.getJob(), context.colonyContext());
                planetRepository.save(target);
            }

            int left = transfer.getPopulation() - landed;
            if (left > 0) {
                // Мест не хватило: остаток ждёт на борту, грузовики остаются занятыми.
                transfer.setPopulation(left);
                transferRepository.save(transfer);
                context.report().add(transfer.getOwnerPlayerId(), "TRANSFER",
                        new MessageKey("turn.transfer.landedPartly", target.getName(), landed, left),
                        context.systemOf(target), target.getId());
                continue;
            }

            transferRepository.delete(transfer);
            context.report().add(transfer.getOwnerPlayerId(), "TRANSFER",
                    new MessageKey("turn.transfer.landed", target.getName(), landed),
                    context.systemOf(target), target.getId());
            log.info("Рейс доставил {} жителей в колонию {}", landed, target.getName());
        }
    }

    /**
     * Жители садятся на рейс — п. 4.1.1. Уходят ТЕ, кого взяли: игрок берёт группу с полосы
     * занятия (01.10.2026), и снимать вместо неё фермеров было бы подменой. Если занятие не
     * названо (ИИ, старый клиент) или на нём столько не набирается, колония отпускает жителей
     * по-прежнему — сама, с самого многочисленного дела.
     */
    private void depart(PlanetEntity from, Integer population, ColonistJob job) {
        PopulationJobs before = colonyService.jobs(from);
        from.setPopulation(from.getPopulation() - population);
        from.setJobs(job != null && before.count(job) >= population
                ? before.plus(job, -population)
                : colonyService.jobs(from));
    }

    /**
     * Жители сходят на планету назначения — п. 4.1.1, и встают на то дело, с которым ехали.
     * <p>
     * <b>Фермер там, где фермерствовать нельзя, встаёт на производство</b> (01.10.2026,
     * решение хозяина проекта): на безжизненном климате фермер не даёт еды вовсе
     * ({@link ColonyService#canFarm}), и привезённый фермер был бы едоком без дела. В MOO II
     * полосы фермеров у такой колонии и нет. Производство, а не наука, — потому что колонию,
     * где нельзя растить еду, держат ради добычи.
     * <p>
     * Без названного дела прибывшие расходятся по-старому: сперва в фермеры, пока колония не
     * кормит себя, остальные в рабочие ({@link PopulationCalculator#absorb}).
     */
    private void land(PlanetEntity target, Integer population, ColonistJob job,
                      ColonyService.ColonyContext context) {
        PopulationJobs before = colonyService.jobs(target);
        target.setPopulation(target.getPopulation() + population);
        if (job == null) {
            target.setJobs(colonyService.jobs(target));
            return;
        }
        ColonistJob landing = job == ColonistJob.FARMERS && !colonyService.canFarm(target, context)
                ? ColonistJob.WORKERS
                : job;
        target.setJobs(before.plus(landing, population));
    }

    /** Сколько грузовиков империи заняты рейсами прямо сейчас — п. 4.1.1. */
    public Integer reservedBy(UUID playerId) {
        return reservedByPlayers(List.of(playerId)).getOrDefault(playerId, 0);
    }

    /** То же для нескольких игроков разом: контекст колоний считает их вместе. */
    public Map<UUID, Integer> reservedByPlayers(Collection<UUID> playerIds) {
        if (playerIds.isEmpty()) {
            return Map.of();
        }
        return transferRepository.findAllByOwnerPlayerIdInOrderByIdAsc(playerIds).stream()
                .collect(Collectors.groupingBy(PopulationTransferEntity::getOwnerPlayerId,
                        Collectors.summingInt(transfer ->
                                populationCalculator.freightersForTransfer(transfer.getPopulation()))));
    }

    /**
     * Грузовики, которыми империя может распорядиться для НОВОГО рейса жителей: всего минус
     * занятые рейсами и минус РЕЗЕРВ ПОДВОЗА (п. 18, 21.12.2026, требование хозяина проекта).
     * Резерв — сколько грузовиков нужно, чтобы развезти еду голодающим колониям этого хода:
     * рейсы его не занимают, иначе при полном трюме еды колонии голодали бы лишь потому, что
     * все грузовики ушли с пассажирами («+еда, +флот — а прирост минус», жалоба с хостинга).
     */
    public Integer freeFreighters(PlayerEntity player) {
        Integer forFood = colonyService.foodFreightersNeeded(player.getId());
        return Math.max(0, player.getFreighters() - reservedBy(player.getId()) - forFood);
    }

    /** Рейсы игрока — для интерфейса: видно, кто куда едет и сколько грузовиков занято. */
    @Transactional(readOnly = true)
    public List<PopulationTransferEntity> transfersOf(UUID playerId) {
        return transferRepository.findAllByOwnerPlayerIdInOrderByIdAsc(List.of(playerId));
    }

    /** Колония назначения пропала — жители возвращаются в колонию отправления. */
    private void returnHome(PopulationTransferEntity transfer, TurnContext context) {
        PlanetEntity home = planetRepository.findById(transfer.getFromPlanetId()).orElse(null);
        if (home != null && transfer.getOwnerPlayerId().equals(home.getOwnerPlayerId())) {
            home.setPopulation(home.getPopulation() + transfer.getPopulation());
            home.setJobs(colonyService.jobs(home));
            planetRepository.save(home);
            context.report().add(transfer.getOwnerPlayerId(), "TRANSFER",
                    new MessageKey("turn.transfer.returned",
                            transfer.getPopulation(), home.getName()),
                    context.systemOf(home), home.getId());
        } else {
            playerEvents.record(transfer.getGameId(), transfer.getOwnerPlayerId(), context.turn(),
                    "TRANSFER", new MessageKey("turn.transfer.nowhere"));
        }
        transferRepository.delete(transfer);
    }
}
