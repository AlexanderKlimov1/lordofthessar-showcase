package com.sddnw.server.service;

import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.enums.ColonyAcquisition;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.dto.ColonizeRequest;
import com.sddnw.server.dto.FleetLandingRequest;
import com.sddnw.server.dto.InvadeRequest;
import com.sddnw.server.dto.InvasionResultDto;
import com.sddnw.server.dto.MoveQueueRequest;
import com.sddnw.server.dto.BuildModeRequest;
import com.sddnw.server.web.error.BadRequestException;
import com.sddnw.server.dto.EnqueueTemplateRequest;
import com.sddnw.server.dto.PlanetDto;
import com.sddnw.server.dto.BuildNowRequest;
import com.sddnw.server.dto.BuyProjectsRequest;
import com.sddnw.server.dto.QueueProjectsRequest;
import com.sddnw.server.dto.StarSystemDto;
import com.sddnw.server.dto.TemplateLaidDto;
import com.sddnw.server.dto.SellBuildingRequest;
import com.sddnw.server.dto.SetPopulationRequest;
import com.sddnw.server.dto.SetProjectRequest;
import com.sddnw.server.dto.TransferPopulationRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Действия игрока с планетой — п. 4.1 и п. 10.
 * <p>
 * Тонкая прослойка между контроллером и {@link ColonyService}: проверяет доступ к партии
 * и приводит изменённую планету к виду для клиента. Сама механика колонии живёт в
 * {@link ColonyService}, а собрать её ответ он не может — карту планеты строит
 * {@link GameMapper}, который на него же и опирается.
 * <p>
 * Возвращается всегда планета целиком: и перераспределение жителей, и смена стройки
 * меняют выработку, доход и рождаемость колонии, поэтому клиенту нужна свежая карточка,
 * а не подтверждение действия.
 */
@Service
public class PlanetService {

    private final GameAccess gameAccess;
    private final IntelService intelService;
    private final ColonyService colonyService;
    private final GroundCombatService groundCombatService;
    private final ExpeditionService expeditionService;
    private final PopulationTransferService transferService;
    private final GameMapper gameMapper;
    private final BuildTemplateService buildTemplates;
    private final Messages messages;

    /** Журнал отмены в пределах хода — пункт 74. Полем: конструктор и так длинен. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TurnUndoService undo;

    public PlanetService(GameAccess gameAccess,
                         ColonyService colonyService,
                         GroundCombatService groundCombatService,
                         ExpeditionService expeditionService,
                         PopulationTransferService transferService,
                         GameMapper gameMapper,
                         BuildTemplateService buildTemplates,
                         IntelService intelService,
                         Messages messages) {
        this.messages = messages;
        this.intelService = intelService;
        this.buildTemplates = buildTemplates;
        this.transferService = transferService;
        this.gameAccess = gameAccess;
        this.colonyService = colonyService;
        this.groundCombatService = groundCombatService;
        this.expeditionService = expeditionService;
        this.gameMapper = gameMapper;
    }

    /** Перераспределение жителей колонии между фермерами, рабочими и учёными — п. 4.1. */
    @Transactional
    public PlanetDto setPopulation(UUID gameId, UUID planetId, SetPopulationRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return gameMapper.toPlanet(colonyService.setPopulation(player, planetId, request));
    }

    /**
     * Перевозка жителей в другую свою колонию — п. 4.1.1.
     * <p>
     * Грузовой флот резервируется по грузовику на единицу населения и освобождается,
     * когда рейс дойдёт. В ответ идёт колония-отправитель: жители сходят с неё сразу.
     */
    @Transactional
    public PlanetDto transferPopulation(UUID gameId, UUID planetId, TransferPopulationRequest request) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, request.accessToken());
        return gameMapper.toPlanet(transferService.send(
                game, player, planetId, request.targetPlanetId(), request.population(),
                request.job(), request.targetJob() != null ? request.targetJob() : request.job()));
    }

    /** Смена стройки колонии — п. 10: здание, дома, товары или колониальная база. */
    @Transactional
    public PlanetDto setProject(UUID gameId, UUID planetId, SetProjectRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return gameMapper.toPlanet(colonyService.setProject(player, planetId, request));
    }

    /** Выкуп стройки колонии за кредиты — п. 10: достроится тем же ходом. */
    @Transactional
    public PlanetDto buyProject(UUID gameId, UUID planetId, String accessToken) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, accessToken);
        Integer creditsBefore = player.getCredits();
        Integer pointsBefore = colonyService.projectPointsOf(planetId);
        PlanetEntity planet = colonyService.buyProject(player, planetId);
        PlanetDto shown = gameMapper.toPlanet(planet);
        // Выкуп отменяется до конца хода (пункт 74): сколько было единиц и сколько заплачено.
        if (undo != null) {
            undo.record(game, player, TurnUndoService.BUY, new TurnUndoService.Bought(planetId,
                    planet.getProjectCode(), planet.getProjectDesignId(),
                    shown.colony() == null ? null : shown.colony().projectName(),
                    pointsBefore, planet.getProjectPoints(), creditsBefore - player.getCredits()));
        }
        return shown;
    }

    /**
     * Продажа постройки колонии — п. 10.
     * <p>
     * Ход берётся у самой партии: им колония отмечает, что своё за этот ход уже продала,
     * — у игрока спрашивать нечего.
     */
    @Transactional
    public PlanetDto sellBuilding(UUID gameId, UUID planetId, SellBuildingRequest request) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, request.accessToken());
        Integer creditsBefore = player.getCredits();
        Integer builtTurn = colonyService.builtTurnOf(planetId, request.buildingCode());
        PlanetEntity planet = colonyService.sellBuilding(player, planetId, request.buildingCode(), game.getTurn());
        // Продажа отменяется до конца хода (пункт 74): здание вернётся с прежним ходом постройки.
        if (undo != null) {
            undo.record(game, player, TurnUndoService.SELL, new TurnUndoService.Sold(planetId,
                    request.buildingCode(), builtTurn, player.getCredits() - creditsBefore));
        }
        return gameMapper.toPlanet(planet);
    }

    /** Добавить проект в очередь стройки колонии — п. 10. */
    @Transactional
    public PlanetDto enqueue(UUID gameId, UUID planetId, SetProjectRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return gameMapper.toPlanet(colonyService.enqueue(player, planetId, request));
    }

    /**
     * Заложить колонии шаблон стройки — п. 10, миграция 079.
     * <p>
     * Шаблон берётся СВОЙ — у записи, которой принадлежит пропуск партии. Читается он
     * ДО игровой транзакции: записи живут во втором источнике данных, и в одном методе
     * двух менеджеров транзакций не бывает.
     */
    @Transactional
    public TemplateLaidDto enqueueTemplate(UUID gameId, UUID planetId, EnqueueTemplateRequest request,
                                           UUID accountId) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        ColonyService.TemplateOutcome outcome =
                colonyService.enqueueTemplate(player, planetId, templateCodes(accountId, request), Boolean.TRUE);
        return new TemplateLaidDto(gameMapper.toPlanet(outcome.planet()), outcome.skipped().stream()
                .map(skip -> new TemplateLaidDto.Skipped(messages.display(skip.name()), messages.display(skip.reason())))
                .toList());
    }

    /**
     * Порядок стройки по умолчанию новой колонии — 21.10.2026, решение хозяина проекта: шаблон учётной
     * записи, отмеченный для этого случая (корабль, база, захват), закладывается тем же путём, что и
     * шаблон руками ({@code ColonyService.enqueueTemplate}): что колонии сейчас не по силам, молча
     * пропускается. Заводится только по действию ЧЕЛОВЕКА — сюда и приходят все его заселения и
     * захваты; колонии ИИ стройку выбирают сами.
     * <p>
     * Ничего не легло — тихо: отказ из {@code enqueueTemplate}, позванного через прокси, пометил бы
     * игровую транзакцию на откат, и шаблон из одних неизученных зданий отменил бы саму колонию.
     */
    private void defaultOrder(PlayerEntity player, UUID planetId, ColonyAcquisition kind) {
        defaultOrder(player, planetId, kind, null, null);
    }

    /**
     * Порядок стройки новой колонии с выбором игрока — 21.10.2026, решение хозяина проекта: при
     * заселении игрок называет сохранённый порядок ({@code templateId}) или отказывается от него
     * ({@code none}); не сказал ничего — порядок по умолчанию для этого случая, как прежде.
     */
    private void defaultOrder(PlayerEntity player, UUID planetId, ColonyAcquisition kind,
                              UUID templateId, Boolean none) {
        if (player.getAccountId() == null || Boolean.TRUE.equals(none)) {
            return;
        }
        java.util.Optional<List<String>> codes = templateId != null
                ? java.util.Optional.of(buildTemplates.require(player.getAccountId(), templateId).projects())
                : buildTemplates.defaultFor(player.getAccountId(), kind);
        codes.filter(list -> !list.isEmpty())
                .ifPresent(list -> colonyService.enqueueTemplate(player, planetId, list, Boolean.FALSE));
    }

    /** Коды шаблона: своя транзакция истории, отдельно от игровой. */
    private List<String> templateCodes(UUID accountId, EnqueueTemplateRequest request) {
        return buildTemplates.require(accountId, request.templateId()).projects();
    }

    /**
     * Как колония ведёт очередь — п. 10: повтор по кругу и автострой.
     * <p>
     * Транзакция ЗДЕСЬ, а не только в {@code ColonyService}: ответ собирает `GameMapper`,
     * и он достаёт у планеты звёздную систему — ленивую ссылку, которой вне сессии нет.
     * Забыв аннотацию, получаешь `LazyInitializationException` и ответ 500 на действии,
     * которое отработало правильно.
     */
    /** Жители колонии — минимум еды и грязи, остальные в науку ({@link ColonyService#minimalJobs}). */
    @Transactional
    public PlanetDto minimalJobs(UUID gameId, UUID planetId, String accessToken) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, accessToken);
        return gameMapper.toPlanet(colonyService.minimalJobs(player, planetId));
    }

    /** «Расстановка по умолчанию» всем колониям игрока разом — сцена «Колонии» (25.10.2026). */
    @Transactional
    public List<PlanetDto> minimalJobsAll(UUID gameId, String accessToken) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, accessToken);
        return colonyService.minimalJobsAll(player).stream().map(gameMapper::toPlanet).toList();
    }

    @Transactional
    public PlanetDto setBuildMode(UUID gameId, UUID planetId, BuildModeRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return gameMapper.toPlanet(colonyService.setBuildMode(player, planetId, request));
    }

    /**
     * Добавить один проект в очередь сразу многим колониям — п. 10.
     * <p>
     * Приказ из списка колоний: меняются все колонии набора или ни одна — отказ хотя бы
     * одной откатывает всё. Возвращаются они все: у каждой изменилась очередь, а у иной
     * и сама стройка.
     */
    @Transactional
    public List<PlanetDto> enqueueAll(UUID gameId, QueueProjectsRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        // Список проектов (20.10.2026) — очередь окна стройки набора колоний: каждый проект встаёт следом
        // за прежним у каждой колонии, и всё в одной транзакции — отказ любого откатывает весь приказ.
        List<String> codes = request.projectCodes() != null && !request.projectCodes().isEmpty()
                ? request.projectCodes()
                : request.projectCode() == null ? List.of() : List.of(request.projectCode());
        if (codes.isEmpty()) {
            throw new BadRequestException("colony.queueNothing");
        }
        java.util.Map<UUID, PlanetEntity> changed = new java.util.LinkedHashMap<>();
        for (String code : codes) {
            SetProjectRequest one = new SetProjectRequest(request.accessToken(), code, request.top(), null);
            colonyService.enqueueAll(player, request.planetIds(), one)
                    .forEach(planet -> changed.put(planet.getId(), planet));
        }
        return changed.values().stream().map(gameMapper::toPlanet).toList();
    }

    /**
     * Изученное здание — текущей стройкой всем колониям, где оно по силам (20.10.2026, галочка «К постройке» в сцене
     * прорыва): прежняя стройка уходит первой в очередь.
     */
    @Transactional
    public List<PlanetDto> buildNowEverywhere(UUID gameId, BuildNowRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return colonyService.buildNowEverywhere(player, request.projectCode()).stream()
                .map(gameMapper::toPlanet)
                .toList();
    }

    /**
     * Выкуп стройки набору колоний — п. 10 (20.10.2026): все или ни одной. Каждая колония выкупается тем же путём,
     * что и по одной (и пишет свою строку отмены), а отказ любой — не хватило казны, нечего выкупать — откатывает
     * весь приказ: наполовину купленный набор игрок не просил.
     */
    @Transactional
    public List<PlanetDto> buyAll(UUID gameId, BuyProjectsRequest request) {
        List<PlanetDto> bought = new java.util.ArrayList<>(request.planetIds().size());
        for (UUID planetId : request.planetIds()) {
            bought.add(buyProject(gameId, planetId, request.accessToken()));
        }
        return bought;
    }

    /** Убрать проект из очереди стройки — п. 10. */
    @Transactional
    public PlanetDto removeFromQueue(UUID gameId, UUID planetId, Integer index, String accessToken) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, accessToken);
        return gameMapper.toPlanet(colonyService.removeFromQueue(player, planetId, index));
    }

    /** Переставить проект в очереди стройки — п. 10. */
    @Transactional
    public PlanetDto moveInQueue(UUID gameId, UUID planetId, Integer index, MoveQueueRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        return gameMapper.toPlanet(colonyService.moveInQueue(player, planetId, index, request.toIndex()));
    }

    /**
     * Высадка десанта на чужую колонию той же системы — п. 12.
     * <p>
     * Возвращается и сам исход боя, и система целиком: в ней изменились обе планеты —
     * та, что отправила десант, и та, за которую бились.
     */
    @Transactional
    public InvasionResultDto invade(UUID gameId, UUID planetId, InvadeRequest request) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, request.accessToken());
        GroundCombatService.Outcome outcome =
                groundCombatService.invade(player, game.getTurn(), planetId, request);
        if (Boolean.TRUE.equals(outcome.captured())) {
            defaultOrder(player, request.targetPlanetId(), ColonyAcquisition.CAPTURED);
        }

        StarSystemEntity system = colonyService.planet(planetId).getStarSystem();
        return new InvasionResultDto(
                outcome.captured(),
                outcome.survivors(),
                outcome.attackPower(),
                outcome.defencePower(),
                gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId())));
    }

    /**
     * Заселение планеты колониальным кораблём — п. 4.1: расселение за пределы своей
     * системы, ради которого корабль и строили.
     * <p>
     * Возвращается система целиком: в ней появилась колония, а во флоте стало на корабль
     * меньше.
     */
    @Transactional
    public StarSystemDto colonizeFromFleet(UUID gameId, UUID fleetId, FleetLandingRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        PlanetEntity founded = expeditionService.colonize(player, fleetId, request.targetPlanetId());
        defaultOrder(player, founded.getId(), ColonyAcquisition.SHIP, request.buildTemplateId(),
                request.noBuildTemplate());
        StarSystemEntity system = founded.getStarSystem();
        return gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId()));
    }

    /**
     * Застава с корабля-заставы — п. 8: жителей она не даёт, но раздвигает дальность
     * империи, а с ней и всё, куда та может долететь.
     */
    @Transactional
    public StarSystemDto outpostFromFleet(UUID gameId, UUID fleetId, FleetLandingRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        StarSystemEntity system = expeditionService
                .outpost(player, fleetId, request.targetPlanetId())
                .getStarSystem();
        return gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId()));
    }

    /**
     * Высадка десанта с транспортов — п. 12: захват чужой колонии в любой системе, куда
     * долетел флот.
     */
    @Transactional
    public InvasionResultDto invadeFromFleet(UUID gameId, UUID fleetId, FleetLandingRequest request) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, request.accessToken());
        GroundCombatService.Outcome outcome = expeditionService.invade(
                player, fleetId, request.targetPlanetId(), game.getTurn(), game.getId());
        if (Boolean.TRUE.equals(outcome.captured())) {
            defaultOrder(player, request.targetPlanetId(), ColonyAcquisition.CAPTURED);
        }

        StarSystemEntity system = colonyService.planet(request.targetPlanetId()).getStarSystem();
        return new InvasionResultDto(
                outcome.captured(),
                outcome.survivors(),
                outcome.attackPower(),
                outcome.defencePower(),
                gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId())));
    }

    /**
     * Подчинение чужой колонии телепатами — п. 7, п. 12.
     * <p>
     * Возвращается система целиком: колония меняет хозяина вместе с жителями, и соседние
     * планеты на экране должны увидеть это сразу.
     */
    @Transactional
    public StarSystemDto mindControlFromFleet(UUID gameId, UUID fleetId,
                                              FleetLandingRequest request) {
        GameEntity game = gameAccess.requireRunningGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, request.accessToken());
        PlanetEntity planet = expeditionService.mindControl(
                player, fleetId, request.targetPlanetId(), game.getTurn(), game.getId());
        defaultOrder(player, planet.getId(), ColonyAcquisition.CAPTURED);

        StarSystemEntity system = planet.getStarSystem();
        return gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId()));
    }

    /**
     * Заселение планеты готовой колониальной базой — п. 4.1.
     * <p>
     * Возвращается система целиком, а не одна планета: заселение меняет сразу две —
     * новую колонию и ту, что сняла с себя готовую базу.
     */
    @Transactional
    public StarSystemDto colonize(UUID gameId, UUID planetId, ColonizeRequest request) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, request.accessToken());
        PlanetEntity founded = colonyService.colonize(player, planetId, request);
        defaultOrder(player, founded.getId(), ColonyAcquisition.BASE, request.buildTemplateId(),
                request.noBuildTemplate());
        StarSystemEntity system = founded.getStarSystem();
        return gameMapper.toSystem(system, colonyService.context(system.getPlanets()),
                        intelService.presentLens(player, system.getId()));
    }
}
