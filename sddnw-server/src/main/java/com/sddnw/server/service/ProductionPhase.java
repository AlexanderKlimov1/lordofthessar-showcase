package com.sddnw.server.service;

import com.sddnw.server.domain.Building;
import com.sddnw.server.domain.BuildingEffects;
import com.sddnw.server.domain.ColonyProject;
import com.sddnw.server.domain.ShipStats;
import com.sddnw.server.domain.entity.PlanetBuildingEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.ShipDesignEntity;
import com.sddnw.server.domain.enums.ShipRole;
import com.sddnw.server.repository.PlanetBuildingRepository;
import com.sddnw.server.service.stub.TurnPhase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Фаза производства и дохода в конце хода — п. 10.
 * <p>
 * Идёт после роста населения и до исследований, как в MOO II: там ход считает сначала
 * население, потом выработку, потом достраивает здания.
 * <p>
 * Производство колонии уходит в её проект. Здание накапливает единицы производства до
 * своей стоимости и достраивается; остаток переходит в следующую стройку, как накопленное
 * производство колонии в MOO II. Дома и товары не достраиваются никогда: их вклад уже
 * учтён — дома в приросте населения, товары в доходе колонии. Колониальная база
 * достраивается, но здания не оставляет: она поднимает на колонии флаг, по которому
 * игрок выбирает планету системы для заселения — п. 4.1. Так же устроен шпион (п. 13):
 * достроенный агент уходит империи, а не остаётся на планете.
 * <p>
 * Доход всех колоний игрока идёт в его казну. <b>Пустой стройки у колонии не остаётся:</b>
 * достроив последнее и не найдя ничего в очереди, она переходит на товары — в MOO II
 * стройка не бывает пустой, и произведённому всегда есть куда деться.
 */
@Service
public class ProductionPhase implements TurnPhase {

    private static final Logger log = LoggerFactory.getLogger(ProductionPhase.class);

    private final PlanetBuildingRepository planetBuildingRepository;
    private final ColonyService colonyService;
    private final EspionageService espionageService;
    private final FleetService fleetService;
    private final ShipDesignService shipDesignService;
    private final RaceService raceService;
    private final CommandRules commandRules;
    private final BuildingCatalog buildingCatalog;
    /** Наука колонии до и после достройки — для строки «во что вылилось» (field-backlog, пункт 12). */
    private final PopulationCalculator populationCalculator;
    private final PopulationTransferService transferService;

    private final GalacticEffects galacticEvents;

    private final LeaderBonusService leaderBonuses;

    public ProductionPhase(PlanetBuildingRepository planetBuildingRepository,
                           ColonyService colonyService,
                           EspionageService espionageService,
                           FleetService fleetService,
                           ShipDesignService shipDesignService,
                           RaceService raceService,
                           CommandRules commandRules,
                           BuildingCatalog buildingCatalog,
                           PopulationCalculator populationCalculator,
                           PopulationTransferService transferService,
                           GalacticEffects galacticEvents,
                           LeaderBonusService leaderBonuses) {
        this.galacticEvents = galacticEvents;
        this.leaderBonuses = leaderBonuses;
        this.populationCalculator = populationCalculator;
        this.transferService = transferService;
        this.commandRules = commandRules;
        this.buildingCatalog = buildingCatalog;
        this.planetBuildingRepository = planetBuildingRepository;
        this.colonyService = colonyService;
        this.espionageService = espionageService;
        this.fleetService = fleetService;
        this.shipDesignService = shipDesignService;
        this.raceService = raceService;
    }

    @Override
    public Integer order() {
        return 7;
    }

    @Override
    public String name() {
        return "Производство и доход";
    }

    @Override
    public void apply(TurnContext context) {
        List<PlanetBuildingEntity> completed = new ArrayList<>();
        Map<UUID, Integer> incomeByPlayer = new HashMap<>();

        // Колонии систем под аномалией и блокадой угря не строят (п. 11.1, события MOO II, 22.10.2026).
        java.util.Set<UUID> frozen = galacticEvents.frozenSystems(context);
        // Блокада — п. 15 (перенос MOO II): хозяину строкой на систему, каждый ход, пока она стоит.
        java.util.Set<String> blockadeReported = new java.util.HashSet<>();
        for (PlanetEntity planet : context.colonies()) {
            // ОТЛОЖЕННЫЙ ШТРАФ СМЕНЫ СТРОЙКИ (19.12.2026, жалоба игрока): смена руками больше не режет
            // запас в момент клика — первая смена хода помнит, с чего ушли, а здесь, в конце хода,
            // запас и режется, и только если стройка к его концу действительно другая. Вернувшие
            // прежнюю не платят ничего; у ИИ отметок не бывает — он решает внутри посчитанного хода
            // и платит сразу (`applySwitch`).
            colonyService.resolveSwitch(planet, context.colonyContext());
            if (context.colonyContext().blockaded(planet)
                    && blockadeReported.add(planet.getOwnerPlayerId() + "|" + planet.getStarSystem().getId())) {
                context.report().add(planet.getOwnerPlayerId(), "BLOCKADE",
                        new MessageKey("turn.blockade", planet.getStarSystem().getName()),
                        planet.getStarSystem().getId(), planet.getId());
            }
            Integer income = colonyService.income(planet, context.colonyContext());
            incomeByPlayer.merge(planet.getOwnerPlayerId(), income, Integer::sum);
            reportLoss(planet, income, context);
            if (frozen.contains(planet.getStarSystem().getId())) {
                continue;
            }
            build(planet, context).ifPresent(completed::add);
            advanceQueue(planet, context);
        }

        planetBuildingRepository.saveAll(completed);
        trainAtAcademies(context);
        /*
          Содержание флота за ход — на игрока (21.12.2026, п. 14): перебор командных очков и
          занятые грузовики, те же деньги, что уходят из казны ниже. Поле читает состав
          партии (PlayerDto.fleetUpkeep), чтобы Income/Treasury и бюджет показывали честный
          доход. Сначала обнуляется ВСЕМ — флот мог и исчезнуть, и прошлая цифра не должна
          жить дальше посчитанного хода; затем обе платы дописывают в него своё.
        */
        Map<UUID, Integer> upkeepByPlayer = new HashMap<>();
        for (PlayerEntity player : context.players()) {
            upkeepByPlayer.put(player.getId(), 0);
        }
        payCommandPoints(context, incomeByPlayer, upkeepByPlayer);
        payFreighters(context, incomeByPlayer, upkeepByPlayer);
        for (PlayerEntity player : context.players()) {
            player.setFleetUpkeep(upkeepByPlayer.getOrDefault(player.getId(), 0));
        }
        payTreasuries(context, incomeByPlayer);
        payDebts(context);
    }

    /**
     * Достроила — берётся следующее из очереди, а если очередь пуста, то накопление (п. 10;
     * до 21.10.2026 — товары).
     * <p>
     * Любая законченная стройка гасит код проекта, и это единственная примета того, что
     * колония освободилась: дома и товары не кончаются никогда.
     * <p>
     * <b>Дома и товары встают в очередь, как любая другая стройка</b> (решение хозяина
     * проекта, 30.09.2026). Дойдя до них, колония берёт их на стапель и остаётся на них,
     * пока игрок не сменит стройку: они не кончаются, и всё, что стоит за ними, ждёт. Раньше
     * бесконечное из середины очереди молча ПРОПУСКАЛОСЬ — игрок ставил дома, а они не
     * строились, и понять это было нечем. Заперта очередь за ними не навсегда: строку за
     * домами берут на стапель кнопкой «строить сейчас», а экран колонии об этом предупреждает
     * (`build.queue.stalled`).
     * <p>
     * <b>Пустой стройки у колонии не остаётся.</b> В MOO II колония всегда что-то строит,
     * и «строить нечего» там значит товары: производство идёт в казну, а не пропадает.
     * <p>
     * Остаток производства сверх стоимости уже лежит на колонии и уходит в новую стройку
     * сам: в MOO II накопленное при переходе не пропадает. Вложиться в неё колония
     * успеет со следующего хода — производство этого хода уже потрачено.
     * <p>
     * Очередь правится копией: у колонки свой преобразователь, и правку списка на месте
     * Hibernate не заметил бы (см. {@code ColonyService.enqueue}).
     */
    private void advanceQueue(PlanetEntity planet, TurnContext context) {
        /*
          «Колония свободна» — это ПУСТАЯ стройка или ТОВАРЫ, а не только пустая.

          Пустой стройки у колонии не бывает: достроив, она сама переходит на товары
          (ниже). Значит, колония с включённым автостроем, добравшись до товаров, осталась
          бы на них навсегда — автострой не сработал бы ни разу, и проверка прогона это
          поймала сразу. Товары и есть «делать нечего», и ровно так же считает свободной
          колонию ИИ (`AiEmpireService.projects`).

          Товары при этом свободой считаются ТОЛЬКО для автостроя: без него игрок ставит
          их нарочно — производство идёт в казну, — и снимать его выбор игре незачем.
         */
        // Накопление — тоже «ничего не выбрано» (21.10.2026): очередь и автострой занимают его сразу.
        Boolean idle = Boolean.TRUE.equals(ColonyProject.idle(planet.getProjectCode()))
                || (Boolean.TRUE.equals(planet.getAutoBuild())
                    && ColonyProject.TRADE_GOODS.equals(planet.getProjectCode()));
        if (!idle) {
            return;
        }
        if (planet.getBuildQueue().isEmpty()) {
            /*
              AUTO BUILD оригинала (п. 10): колония сама берёт следующее дело — самое
              быстроокупаемое из доступного, по тому же правилу, по которому выбирает ИИ
              (`AutoBuildRules`). Затем и заводят автострой: к концу партии колоний два
              десятка, и открывать каждую ради одной кнопки — не игра, а работа.
             */
            String chosen = autoBuild(planet, context);
            if (chosen != null) {
                leaveStorage(planet, chosen, context);
                planet.setProjectCode(chosen);
                planet.setProjectDesignId(null);
                context.report().add(planet.getOwnerPlayerId(), "BUILD_QUEUE",
                        new MessageKey("turn.build.auto", planet.getName()),
                        context.systemOf(planet), planet.getId());
                log.info("Колония {} взяла {} автостроем на ходу {}",
                        planet.getName(), chosen, context.turn());
                return;
            }
            /*
              Строить нечего — колония переходит на НАКОПЛЕНИЕ (21.10.2026, решение хозяина
              проекта; прежде на товары): производство копится в запасе и уйдёт в следующее
              здание или корабль. Пустая стройка молча съедала производство, товары молча
              продавали его в казну — а игрок, не успевший выбрать, хотел его сохранить.
              Уже стоящая на накоплении колония на нём и остаётся.
             */
            // Колония ИИ остаётся с пустым стапелем (22.10.2026): ИИ выбирает ей дело в этом же ходу
            // (его фаза идёт следом), и остаток достроенного переходит без потерь. Встань она на
            // накопление — уход из него стоил бы 70% остатка каждый раз, и экономика ИИ, мерянная
            // без этого, тихо просела бы.
            boolean human = owner(context, planet.getOwnerPlayerId())
                    .map(player -> player.getPlayerType() == com.sddnw.server.domain.enums.PlayerType.HUMAN)
                    .orElse(Boolean.FALSE);
            if (planet.getProjectCode() == null && human) {
                planet.setProjectCode(ColonyProject.STORAGE);
                planet.setProjectDesignId(null);
            }
            return;
        }

        List<String> queue = new ArrayList<>(planet.getBuildQueue());
        String next = queue.remove(0);
        /*
          REPEAT BUILD оригинала (п. 10): взятое возвращается в конец очереди, и колония
          строит тот же список по кругу.

          Возвращается ТОЛЬКО ПОВТОРЯЕМОЕ — корабли, шпион, грузовики. Здание строится на
          планете однажды, и вернувшееся в очередь оно упёрлось бы в уникальность
          (planet_id, building_code): на этих граблях однажды встала вся партия ИИ, и
          повторять их ради кнопки незачем. Бесконечное не возвращается тем более — оно и
          с очереди-то не уходит.
         */
        if (Boolean.TRUE.equals(planet.getRepeatBuild())
                && Boolean.TRUE.equals(ColonyProject.repeatable(next))
                && queue.size() < ColonyProject.QUEUE_LIMIT) {
            queue.add(next);
        }
        planet.setBuildQueue(queue);

        leaveStorage(planet, next, context);
        // Код корабля несёт в себе проект, а планета держит их раздельно — так же, как
        // при выборе стройки руками (п. 8).
        UUID designId = ColonyProject.shipDesign(next);
        planet.setProjectCode(designId == null ? next : ColonyProject.SHIP);
        planet.setProjectDesignId(designId);

        context.report().add(planet.getOwnerPlayerId(), "BUILD_QUEUE",
                new MessageKey("turn.build.queueNext", planet.getName()),
                context.systemOf(planet), planet.getId());
        log.info("Колония {} взяла из очереди {} на ходу {}",
                planet.getName(), next, context.turn());
    }

    /**
     * Уход из накопления стоит запаса и тогда, когда его сменяют очередь или автострой (22.10.2026,
     * решение хозяина проекта, {@link ProductionSwitchRules}): копил колонист — платит за переход.
     * Остаток после достройки (стапель пуст) переходит в следующее без потерь: смены тут нет.
     */
    private void leaveStorage(PlanetEntity planet, String next, TurnContext context) {
        if (ColonyProject.STORAGE.equals(planet.getProjectCode())) {
            colonyService.applySwitch(planet, ColonyProject.STORAGE, next, context.colonyContext());
        }
    }

    /**
     * Производство колонии ПОСЛЕ НАЛОГА (20.12.2026, {@code TaxRules}): ставка империи забирает
     * свою долю в казну один к одному ещё до того, как производство уйдёт в запас, здание или
     * корабль. В оригинале так же (HELP.LBX, «Change Tax Rates»): ставка — доля производства
     * всех колоний, превращаемая в деньги. Забираем здесь, а не в самом расчёте выработки:
     * игроку на экране колонии показывают настоящую выработку, обложение — дело конца хода.
     * Казне прибавляем прямо: игрок управляется этим же ходом, и правка всплывёт его фиксацией.
     */
    private int buildable(PlanetEntity planet, TurnContext context) {
        int made = colonyService.production(planet, context.colonyContext());
        PlayerEntity owner = context.players().stream()
                .filter(one -> one.getId().equals(planet.getOwnerPlayerId()))
                .findFirst().orElse(null);
        int tax = TaxRules.taxed(made, owner == null ? null : owner.getTaxRate());
        if (tax > 0) {
            owner.setCredits(owner.getCredits() + tax);
        }
        return made - tax;
    }

    /**
     * Что возьмёт колония с автостроем — п. 10; {@code null} — автострой выключен или
     * брать нечего.
     * <p>
     * Список доступного спрашивается у {@link ColonyService}, а выбор делает
     * {@link AutoBuildRules} — то же правило окупаемости, по которому выбирает ИИ.
     * Выборка здесь дешёвая: список строится из уже вычитанного контекста хода, в базу за
     * ним не ходят.
     */
    private String autoBuild(PlanetEntity planet, TurnContext context) {
        if (!Boolean.TRUE.equals(planet.getAutoBuild())) {
            return null;
        }
        return colonyService.autoBuildChoice(planet, context.colonyContext());
    }

    /**
     * Вкладывает производство колонии в её стройку и достраивает здание, если накопилось.
     *
     * @return построенное на этом ходу здание, если стройка завершилась
     */
    private Optional<PlanetBuildingEntity> build(PlanetEntity planet, TurnContext context) {
        BuildingEffects effects = context.colonyContext().effects(planet);
        Integer turn = context.turn();

        if (ColonyProject.COLONY_BASE.equals(planet.getProjectCode())) {
            buildColonyBase(planet, effects, context);
            return Optional.empty();
        }

        if (ColonyProject.SPY.equals(planet.getProjectCode())) {
            buildSpy(planet, effects, context);
            return Optional.empty();
        }

        if (ColonyProject.isShip(planet.getProjectCode())) {
            buildShip(planet, effects, context);
            return Optional.empty();
        }

        if (ColonyProject.FREIGHTER.equals(planet.getProjectCode())) {
            buildFreighter(planet, effects, context);
            return Optional.empty();
        }

        if (ColonyProject.isReshape(planet.getProjectCode())) {
            buildReshape(planet, context);
            return Optional.empty();
        }

        if (ColonyProject.isAndroid(planet.getProjectCode())) {
            buildAndroid(planet, context);
            return Optional.empty();
        }

        if (ColonyProject.COLONY_SHIP.equals(planet.getProjectCode())) {
            buildCivilShip(planet, effects, context, ShipRole.COLONY,
                    ColonyProject.COLONY_SHIP_COST, ColonyProject.COLONY_SHIP_SETTLERS,
                    "COLONY_SHIP", "turn.build.civil.colonyShip");
            return Optional.empty();
        }

        if (ColonyProject.OUTPOST_SHIP.equals(planet.getProjectCode())) {
            buildCivilShip(planet, effects, context, ShipRole.OUTPOST,
                    ColonyProject.OUTPOST_SHIP_COST, 0,
                    "OUTPOST_SHIP", "turn.build.civil.outpostShip");
            return Optional.empty();
        }

        if (ColonyProject.TRANSPORT.equals(planet.getProjectCode())) {
            buildCivilShip(planet, effects, context, ShipRole.TRANSPORT,
                    ColonyProject.TRANSPORT_COST, ColonyProject.TRANSPORT_TROOPS,
                    "TRANSPORT", "turn.build.civil.transport");
            return Optional.empty();
        }

        if (ColonyProject.STORAGE.equals(planet.getProjectCode())) {
            // Накопление (21.10.2026): производство ложится в запас и уйдёт в следующую стройку.
            planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
            return Optional.empty();
        }

        Building building = context.colonyContext().catalog().get(planet.getProjectCode());
        if (building == null) {
            // Ничего не строится либо строятся дома или товары — в запас не идёт ничего.
            return Optional.empty();
        }

        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        // Цена — с поправкой изученного (Construction Cost Efficiency, 22.10.2026).
        Integer cost = ColonyService.buildingCost(building, context.colonyContext().effects(planet));
        if (planet.getProjectPoints() < cost) {
            return Optional.empty();
        }

        // Остаток сверх стоимости остаётся на колонии и идёт в следующую стройку.
        planet.setProjectPoints(planet.getProjectPoints() - cost);
        planet.setProjectCode(null);

        // Второй такой же постройки на планете быть не может: в MOO II здание строится
        // однажды. Стройку сюда мог поставить и тот, кто смотрел на устаревший список
        // доступного, — тогда она просто пропадает, а не роняет ход на уникальности.
        if (context.colonyContext().buildings(planet).stream()
                .anyMatch(existing -> existing.code().equals(building.code()))) {
            log.info("Колония {} уже имеет {}: стройка отменена", planet.getName(), building.name());
            return Optional.empty();
        }
        // Столица одна на империю — п. 10.1: вторая, заложенная, пока первая ещё стояла или
        // отстроилась на другой колонии, не встаёт.
        if (CapitolRules.CODE.equals(building.code())
                && Boolean.TRUE.equals(context.colonyContext().hasCapitol(planet.getOwnerPlayerId()))) {
            log.info("У империи колонии {} столица уже есть: стройка отменена", planet.getName());
            return Optional.empty();
        }
        // Во что вылилось решение (field-backlog, пункт 12): выработка колонии до и после — теми
        // же функциями, что считают её ход, а не прибавкой из справочника: процент от нуля это
        // ноль, а прибавка на рабочего зависит от рабочих этой колонии.
        // Только людям: у империи ИИ читателя строки нет, а ход считается и за неё.
        ColonyService.ColonyContext colonyContext = context.colonyContext();
        boolean reads = context.players().stream().anyMatch(player -> player.getId().equals(planet.getOwnerPlayerId())
                && player.getPlayerType() == com.sddnw.server.domain.enums.PlayerType.HUMAN);
        int productionBefore = reads ? colonyService.production(planet, colonyContext) : 0;
        int researchBefore = reads ? research(planet, colonyContext) : 0;
        int incomeBefore = reads ? colonyService.income(planet, colonyContext) : 0;
        context.colonyContext().built(planet, building);
        // Радиационный щит, планетарный щит и барьер делают облучённый мир бесплодным (п. 4.1.2,
        // перенос MOO II) — вместе с вместимостью, как терраформирование.
        if (building.amount(com.sddnw.server.domain.enums.BuildingEffectType.RADIATION_SHIELD) > 0
                && planet.getClimate() == com.sddnw.server.domain.enums.PlanetClimate.RADIATED) {
            planet.setMaxPopulation(populationCalculator.reclimated(planet.getMaxPopulation(), planet.getPlanetSize(),
                    planet.getClimate(), com.sddnw.server.domain.enums.PlanetClimate.BARREN));
            planet.setClimate(com.sddnw.server.domain.enums.PlanetClimate.BARREN);
        }
        int productionGain = reads ? colonyService.production(planet, colonyContext) - productionBefore : 0;
        int researchGain = reads ? research(planet, colonyContext) - researchBefore : 0;
        int incomeGain = reads ? colonyService.income(planet, colonyContext) - incomeBefore : 0;

        PlanetBuildingEntity built = new PlanetBuildingEntity();
        built.setPlanetId(planet.getId());
        built.setBuildingCode(building.code());
        built.setBuiltTurn(turn);

        context.report().add(planet.getOwnerPlayerId(), "BUILDING",
                // Ссылка, а не название: справочник переведён, и название в подстановке
                // выдало бы язык того, кто закончил ход, — п. 3.5.
                new MessageKey("turn.build.building", planet.getName(),
                        CatalogTexts.building(building.code())),
                context.systemOf(planet), planet.getId());
        if (productionGain != 0 || researchGain != 0 || incomeGain != 0) {
            context.report().add(planet.getOwnerPlayerId(), "BUILDING",
                    new MessageKey("turn.build.gain", planet.getName(), CatalogTexts.building(building.code()),
                            signed(productionGain), signed(researchGain), signed(incomeGain)),
                    context.systemOf(planet), planet.getId());
        }
        log.info("Колония {} построила {} на ходу {}", planet.getName(), building.name(), turn);
        return Optional.of(built);
    }

    /** Наука колонии — тем же правилом, что считает очки хода ({@code ResearchService.researchPerTurn}). */
    private int research(PlanetEntity planet, ColonyService.ColonyContext context) {
        return populationCalculator.research(colonyService.jobs(planet).scientists(), context.effects(planet));
    }

    /** Число со знаком для строки отчёта: «+6», «−1», «0». */
    private static String signed(int value) {
        return value > 0 ? "+" + value : value < 0 ? "−" + (-value) : "0";
    }

    /**
     * Вкладывает производство в колониальную базу. Готовая база зданием не становится:
     * она поднимает на колонии флаг, и планету для заселения выбирает игрок — п. 4.1.
     * Пока выбор не сделан, колония строит следующий проект, а остаток производства
     * переходит в него, как и после любой достроенной стройки.
     */
    private void buildColonyBase(PlanetEntity planet, BuildingEffects effects, TurnContext context) {
        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < ColonyProject.COLONY_BASE_COST) {
            return;
        }
        /*
          Готовая база на колонии одна: планету ей выбирает игрок, и второй такой же
          отметки на планете нет. Поэтому достроенная вторая ждёт, пока распорядятся
          первой, — вложенное не пропадает. Иначе колония, которой заказали три базы
          подряд, молча теряла бы производство двух.

          Запас при этом НЕ обрезается до цены базы (21.10.2026): прежде он «вставал на цену
          проекта», и всё сверх неё — накопленное (`STORAGE`) или остаток прошлой стройки —
          пропадало. Производство ожидания ложится в запас и уйдёт в следующую стройку.
         */
        if (Boolean.TRUE.equals(planet.getColonyBaseReady())) {
            context.report().add(planet.getOwnerPlayerId(), "COLONY_BASE",
                    new MessageKey("turn.build.baseWaiting", planet.getName()),
                    context.systemOf(planet), planet.getId());
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() - ColonyProject.COLONY_BASE_COST);
        planet.setProjectCode(null);
        planet.setColonyBaseReady(Boolean.TRUE);

        context.report().add(planet.getOwnerPlayerId(), "COLONY_BASE",
                new MessageKey("turn.build.baseReady", planet.getName()),
                context.systemOf(planet), planet.getId());
        log.info("Колония {} построила колониальную базу на ходу {}", planet.getName(), context.turn());
    }

    /**
     * Вкладывает производство в переделку планеты — п. 4.1.2.1: терраформирование, Гею или
     * искусственную планету. Достроенное меняет саму планету (или тело системы) и уходит в
     * итоги хода; остаток производства переходит в следующую стройку.
     */
    private void buildReshape(PlanetEntity planet, TurnContext context) {
        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        Integer cost = colonyService.reshapeCost(planet);
        if (planet.getProjectPoints() < cost) {
            return;
        }
        Optional<MessageKey> done = colonyService.reshape(planet, context.game().getSeed());
        planet.setProjectPoints(planet.getProjectPoints() - (done.isPresent() ? cost : 0));
        planet.setProjectCode(null);
        done.ifPresent(message -> context.report().add(planet.getOwnerPlayerId(), "BUILDING", message,
                context.systemOf(planet), planet.getId()));
    }

    /**
     * Вкладывает производство в андроида — п. 4.1 (перенос MOO II): готовый встаёт на своё дело
     * счётчиком на планете. Колонии, где места не осталось, достроенный не нужен — стройка
     * снимается, вложенное остаётся колонии.
     */
    private void buildAndroid(PlanetEntity planet, TurnContext context) {
        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < ColonyProject.ANDROID_COST) {
            return;
        }
        String code = planet.getProjectCode();
        planet.setProjectCode(null);
        ColonyService.ColonyContext colonies = context.colonyContext();
        if (!colonyService.androidRoom(planet, colonies)) {
            return;
        }
        planet.setProjectPoints(planet.getProjectPoints() - ColonyProject.ANDROID_COST);
        switch (code) {
            case ColonyProject.ANDROID_FARMER -> planet.setAndroidFarmers(planet.getAndroidFarmers() + 1);
            case ColonyProject.ANDROID_WORKER -> planet.setAndroidWorkers(planet.getAndroidWorkers() + 1);
            default -> planet.setAndroidScientists(planet.getAndroidScientists() + 1);
        }
        context.report().add(planet.getOwnerPlayerId(), "BUILDING",
                new MessageKey("turn.build.android." + code, planet.getName()),
                context.systemOf(planet), planet.getId());
    }

    /**
     * Вкладывает производство в шпиона — п. 13. Готовый агент поступает империи, а не
     * остаётся на планете: колония строит его, но распоряжается им игрок.
     * <p>
     * <b>Шпион готовится своим счётчиком</b> (21.10.2026, решение хозяина проекта): из запаса колонии
     * он не берёт, и остаток после него в запас не уходит — запас тратится на здания и корабли.
     * Остаток остаётся следующему шпиону.
     */
    private void buildSpy(PlanetEntity planet, BuildingEffects effects, TurnContext context) {
        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < ColonyProject.SPY_COST) {
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() - ColonyProject.SPY_COST);
        planet.setProjectCode(null);

        // Владелец берётся из списка игроков хода: он уже загружен, и запрос за ним не нужен.
        owner(context, planet.getOwnerPlayerId()).ifPresent(owner -> {
            // Агент заводится строкой: у него своё задание и свои накопленные очки — п. 13.
            espionageService.recruit(owner.getId(), context.turn());
            owner.setSpies(owner.getSpies() + 1);
            context.report().add(owner.getId(), "SPY",
                    new MessageKey("turn.build.spy", planet.getName()),
                    context.systemOf(planet), planet.getId());
            log.info("Колония {} подготовила шпиона на ходу {}: у империи {} их теперь {}",
                    planet.getName(), context.turn(), owner.getName(), owner.getSpies());
        });
    }

    /**
     * Вкладывает производство в корабль — п. 8. Строится тот проект, который выбрал игрок:
     * от него и стоимость. Готовый корабль встаёт во флот той системы, где стоит колония,
     * — лететь ему пока никуда не нужно, флотом игрок распорядится сам. Остаток
     * производства переходит в следующую стройку.
     * <p>
     * Проекта у стройки может не оказаться: колония начала строить корабль в партии,
     * начатой до появления подсистемы, — тогда берётся первый действующий проект империи.
     */
    private void buildShip(PlanetEntity planet, BuildingEffects effects, TurnContext context) {
        PlayerEntity owner = owner(context, planet.getOwnerPlayerId()).orElse(null);
        if (owner == null) {
            return;
        }

        ShipDesignEntity design = design(planet, owner, context);
        // Вытесненный проект не строится — строится корабль его ячейки (п. 8, 09.10.2026): колония,
        // заказавшая его до правки проекта, переходит на действующий, а у пустой ячейки — на товары.
        if (Boolean.TRUE.equals(design.getObsolete())) {
            var successor = shipDesignService.successor(design);
            if (successor.isEmpty()) {
                // Строить нечего — колония копит (21.10.2026): вложенное не уходит в казну.
                planet.setProjectCode(ColonyProject.STORAGE);
                planet.setProjectDesignId(null);
                return;
            }
            design = successor.get();
            planet.setProjectDesignId(design.getId());
        }
        ShipDesignEntity built = design;
        // ХАРАКТЕРИСТИКИ БЕРУТСЯ ИЗ ПАМЯТКИ ХОДА, а не считаются заново на каждую колонию:
        // один и тот же проект строят разом полтора десятка колоний империи, и прежде
        // каждая из них уходила за его составом в базу отдельным запросом — изнутри
        // посчитанного хода, где всякий запрос заставляет Hibernate сбросить накопленное.
        ShipStats stats = context.shipStats(built.getId(),
                () -> shipDesignService.stats(built, raceService.effects(owner)));

        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < stats.cost()) {
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() - stats.cost());
        planet.setProjectCode(null);
        planet.setProjectDesignId(null);

        UUID systemId = context.systemOf(planet);
        // Корабль колонии с космической академией начинает обученным (п. 8, CrewRules).
        boolean academy = context.colonyContext().buildings(planet).stream()
                .anyMatch(building -> building.amount(com.sddnw.server.domain.enums.BuildingEffectType.SPACE_ACADEMY) > 0);
        var fleet = fleetService.addShip(
                context.game().getId(), planet.getOwnerPlayerId(), systemId, context.turn(), design.getId(), 0,
                academy ? CrewRules.ACADEMY_START_XP : 0);
        // Счёт построенного по проекту — «ваш лучший проект» в конце партии (пункт 98).
        design.setBuilt(design.getBuilt() + 1);
        context.report().add(planet.getOwnerPlayerId(), "SHIP",
                new MessageKey("turn.build.ship",
                        planet.getName(), design.getName(), fleet.getShips()),
                systemId, planet.getId());
        log.info("Колония {} построила корабль «{}» на ходу {}",
                planet.getName(), design.getName(), context.turn());
    }

    /**
     * Проект, который строит колония. Обычно он выбран игроком; если нет — берётся первый
     * действующий проект империи, и колония строит хоть что-то, а не пропадает зря.
     */
    private ShipDesignEntity design(PlanetEntity planet, PlayerEntity owner, TurnContext context) {
        if (planet.getProjectDesignId() == null) {
            ShipDesignEntity fallback = shipDesignService.defaultDesign(context.game(), owner);
            planet.setProjectDesignId(fallback.getId());
            return fallback;
        }
        return shipDesignService.requireOwn(owner, planet.getProjectDesignId());
    }

    /**
     * Вкладывает производство в грузовой флот — п. 4.1.1. Готовые грузовики уходят
     * империи: он не стоит в системе и не воюет, а возит еду голодающим колониям, где бы
     * те ни были. Остаток производства переходит в следующую стройку.
     */
    private void buildFreighter(PlanetEntity planet, BuildingEffects effects, TurnContext context) {
        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < ColonyProject.FREIGHTER_COST) {
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() - ColonyProject.FREIGHTER_COST);
        planet.setProjectCode(null);

        owner(context, planet.getOwnerPlayerId()).ifPresent(owner -> {
            // Заказ — грузовой флот из пяти кораблей, как в MOO II (21.10.2026).
            owner.setFreighters(owner.getFreighters() + ColonyProject.FREIGHTERS_PER_ORDER);
            context.report().add(owner.getId(), "FREIGHTER",
                    new MessageKey("turn.build.freighterFleet",
                            planet.getName(), ColonyProject.FREIGHTERS_PER_ORDER, owner.getFreighters()),
                    context.systemOf(planet), planet.getId());
            log.info("Колония {} построила грузовой корабль на ходу {}: всего {}",
                    planet.getName(), context.turn(), owner.getFreighters());
        });
    }

    /**
     * Вкладывает производство в гражданский корабль — п. 4.1 и п. 12: колониальный
     * корабль или транспорт.
     * <p>
     * Готовый корабль встаёт во флот своей системы вместе со своим грузом — поселенцами
     * или десантом. <b>Жителей колонии этот груз не отнимает</b>: в MOO II у обоих
     * кораблей твёрдая цена в единицах производства (500 и 100), и людей в ней уже
     * посчитали — колония, снаряжая транспорт, не пустеет.
     * <p>
     * Проект корабля империя получает по требованию: колониальный корабль и транспорт в
     * окне дизайна не собираются, у них своя служебная ячейка — п. 8.
     *
     * @param cargo сколько жителей увозит корабль: поселенцы или бойцы
     */
    private void buildCivilShip(PlanetEntity planet, BuildingEffects effects, TurnContext context,
                                ShipRole role, Integer cost, Integer cargo,
                                String eventType, String what) {
        PlayerEntity owner = owner(context, planet.getOwnerPlayerId()).orElse(null);
        if (owner == null) {
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() + buildable(planet, context));
        if (planet.getProjectPoints() < cost) {
            return;
        }

        planet.setProjectPoints(planet.getProjectPoints() - cost);
        planet.setProjectCode(null);

        ShipDesignEntity design = shipDesignService.civilDesign(context.game(), owner, role);
        UUID systemId = context.systemOf(planet);
        fleetService.addShip(context.game().getId(), owner.getId(), systemId, context.turn(),
                design.getId(), cargo);

        context.report().add(owner.getId(), eventType,
                new MessageKey("turn.build.civil", planet.getName(), what),
                systemId, planet.getId());
        log.info("Колония {} построила {} на ходу {}", planet.getName(), what, context.turn());
    }

    /**
     * Убыточная колония — своё событие хода, отдельно от общего дохода империи.
     * <p>
     * Доход империи — сумма, и колония, проедающая казну содержанием зданий, в ней
     * растворяется: империя в плюсе, а колония тянет её вниз, и игрок об этом не узнаёт.
     * Поэтому убыток называется поимённо, с суммой и с содержанием, из которого он вырос.
     * <p>
     * Событие ещё и решает судьбу окна «Результаты хода»: одно лишь пополнение казны его
     * не открывает, а убыток открывает — см. `TurnResults` на клиенте.
     */
    private void reportLoss(PlanetEntity planet, Integer income, TurnContext context) {
        if (income >= 0) {
            return;
        }
        Integer upkeep = context.colonyContext().effects(planet).upkeep();
        context.report().add(planet.getOwnerPlayerId(), "LOSS",
                upkeep > 0
                        ? new MessageKey("turn.colony.lossUpkeep", planet.getName(), income, upkeep)
                        : new MessageKey("turn.colony.loss", planet.getName(), income),
                context.systemOf(planet), planet.getId());
    }

    /**
     * Флот сверх командных очков империи оплачивается казной — п. 8, п. 14.
     * <p>
     * Запас дают колонии (военачальникам — вдвое больше, п. 7), расходуют его корабли по
     * своим корпусам. Пока флот в запас укладывается, он ничего не стоит: в MOO II
     * командные очки это предел, а не налог. Перебор списывается из дохода до того, как
     * тот ляжет в казну, и назван игроку поимённо — иначе доход просто «почему-то» падал
     * бы с каждым новым дредноутом.
     */
    /**
     * Содержание занятых грузовиков — п. 4.1.1, правило MOO II (21.10.2026): подвоз еды этого хода
     * (по грузовику на единицу) и рейсы жителей в пути (по пять на жителя), по половине кредита за
     * грузовик. Рейсы читаются одной выборкой на партию, подвоз уже лежит в контексте колоний.
     */
    private void payFreighters(TurnContext context, Map<UUID, Integer> incomeByPlayer,
                               Map<UUID, Integer> upkeepByPlayer) {
        List<UUID> carriers = context.players().stream()
                .filter(player -> player.getFreighters() != null && player.getFreighters() > 0)
                .map(PlayerEntity::getId)
                .toList();
        if (carriers.isEmpty()) {
            return;
        }
        Map<UUID, Integer> reserved = transferService.reservedByPlayers(carriers);
        for (PlayerEntity player : context.players()) {
            if (!carriers.contains(player.getId())) {
                continue;
            }
            int food = context.coloniesOf(player.getId()).stream()
                    .mapToInt(planet -> context.colonyContext().delivered(planet))
                    .sum();
            int inUse = Math.min(player.getFreighters(),
                    populationCalculator.freightersForFood(food) + reserved.getOrDefault(player.getId(), 0));
            Integer cost = populationCalculator.freighterUpkeep(inUse);
            if (cost == 0) {
                continue;
            }
            incomeByPlayer.merge(player.getId(), -cost, Integer::sum);
            upkeepByPlayer.merge(player.getId(), cost, Integer::sum);
            context.report().add(player.getId(), "FREIGHTER",
                    new MessageKey("turn.freighters.upkeep", inUse, cost));
        }
    }

    private void payCommandPoints(TurnContext context, Map<UUID, Integer> incomeByPlayer,
                                  Map<UUID, Integer> upkeepByPlayer) {
        Map<UUID, Integer> used = fleetService.commandUsedByPlayer(context.game().getId());
        if (used.isEmpty()) {
            return;
        }

        // Прибавки лидеров — одной выборкой на партию, а не на игрока: выборка изнутри хода дорога.
        Map<UUID, LeaderBonusService.Bonuses> officers = leaderBonuses.of(
                context.players().stream().map(PlayerEntity::getId).toList());
        for (PlayerEntity player : context.players()) {
            Integer points = used.getOrDefault(player.getId(), 0);
            if (points == 0) {
                continue;
            }
            List<PlanetEntity> colonies = context.coloniesOf(player.getId());
            long bases = colonies.stream()
                    .filter(planet -> context.colonyContext().buildings(planet).stream()
                            .anyMatch(building -> OrbitalDefenceRules.orbital(building.code())))
                    .count();
            Integer capacity = commandRules.capacity(colonies.size(), raceService.effects(player), (int) bases,
                    context.colonyContext().technologiesByOwner().getOrDefault(player.getId(), java.util.Set.of()),
                    officers.getOrDefault(player.getId(), LeaderBonusService.Bonuses.empty())
                            .empireValue(CommandRules.OPERATIONS));
            Integer cost = commandRules.upkeep(points, capacity);
            if (cost == 0) {
                continue;
            }
            incomeByPlayer.merge(player.getId(), -cost, Integer::sum);
            upkeepByPlayer.merge(player.getId(), cost, Integer::sum);
            context.report().add(player.getId(), "COMMAND",
                    new MessageKey("turn.command.over", points, capacity, cost));
        }
    }

    /**
     * Космическая академия учит стоящие в её системе флоты хозяина — п. 8 ({@link CrewRules}): по
     * очку опыта за ход на каждую академию. Академии считаются по постройкам хода.
     */
    private void trainAtAcademies(TurnContext context) {
        Map<UUID, Map<UUID, Integer>> academies = new HashMap<>();
        for (PlanetEntity planet : context.colonies()) {
            if (context.colonyContext().buildings(planet).stream()
                    .anyMatch(building -> building.amount(com.sddnw.server.domain.enums.BuildingEffectType.SPACE_ACADEMY) > 0)) {
                academies.computeIfAbsent(context.systemOf(planet), key -> new HashMap<>())
                        .merge(planet.getOwnerPlayerId(), 1, Integer::sum);
            }
        }
        fleetService.trainAtAcademies(context.game().getId(), academies);
    }

    /** Казна игрока пополняется доходом его колоний; уйти в минус она может — это долг. */
    private void payTreasuries(TurnContext context, Map<UUID, Integer> incomeByPlayer) {
        for (PlayerEntity player : context.players()) {
            Integer income = incomeByPlayer.getOrDefault(player.getId(), 0);
            if (income == 0) {
                continue;
            }
            player.setCredits(player.getCredits() + income);
            context.report().add(player.getId(), "INCOME",
                    new MessageKey("turn.income.empire",
                            (income > 0 ? "+" : "") + income, player.getCredits()));
        }
    }

    /**
     * ПУСТАЯ КАЗНА ЗАСТАВЛЯЕТ РАСПРОДАВАТЬСЯ — п. 10, п. 11.1 (правило оригинала).
     * <p>
     * «To prevent your treasury from becoming negative the game automatically scraps
     * things» (руководство патча 1.50). До этой правки минус в казне не значил ровно
     * НИЧЕГО: `setCredits` уводил её сколь угодно глубоко, и никто этого не замечал.
     * Реплей партии показал, чем это оборачивается: сильнейшая сборка круга 5 ушла в долг
     * на 272-м ходу и закончила партию с −56 690 кредитов, продолжая строить всё те же
     * здания. Империя строила больше, чем может кормить, и игра ей не возражала.
     * <p>
     * <b>Что продаётся.</b> Самое дорогое в содержании: именно оно и есть причина долга, а
     * казна получает половину цены ({@link PopulationCalculator#sellValue}). Продажа идёт
     * тем же путём, каким продаёт игрок ({@link ColonyService#sellBuilding}) — второго
     * свода правил продажи в игре нет, и предел «одна постройка с колонии за ход»
     * соблюдается сам собой. Он же и ограничивает распродажу: за ход империя избавляется
     * не больше чем от одного здания на колонию, и долг гасится за несколько ходов, а не
     * обвалом.
     * <p>
     * <b>Чего здесь пока нет.</b> В оригинале первыми идут под нож КОРАБЛИ («a correct
     * number of ships is scrapped to cover your debt»), и это правильный порядок для долга,
     * выросшего из флота. У нас флот оплачивается только перебором командных очков
     * ({@link CommandRules}), и долги в замерах росли из содержания зданий — поэтому
     * начато со зданий. Списание кораблей — следующий шаг, и место для него здесь же.
     */
    private void payDebts(TurnContext context) {
        for (PlayerEntity player : context.players()) {
            if (player.getCredits() >= 0) {
                continue;
            }
            for (PlanetEntity colony : sortedColonies(context, player)) {
                if (player.getCredits() >= 0) {
                    break;
                }
                if (context.turn().equals(colony.getSoldTurn())) {
                    continue;
                }
                Building dearest = context.colonyContext().buildings(colony).stream()
                        .filter(building -> building.upkeep() > 0)
                        // Дороже всех в содержании — и при равенстве по коду: партия
                        // обязана повторяться до последнего числа (этап 0).
                        .max(Comparator.comparing(Building::upkeep)
                                .thenComparing(Comparator.comparing(Building::code).reversed()))
                        .orElse(null);
                if (dearest == null) {
                    continue;
                }
                colonyService.sellBuilding(player, colony.getId(), dearest.code(), context.turn());
                context.colonyContext().sold(colony, dearest.code());
                context.report().add(player.getId(), "DEBT",
                        new MessageKey("turn.debt.sold", colony.getName(),
                                CatalogTexts.building(dearest.code()), player.getCredits()),
                        context.systemOf(colony), colony.getId());
                log.info("Долг империи {}: продано {} на {} — в казне {}",
                        player.getName(), dearest.code(), colony.getName(), player.getCredits());
            }
        }
    }

    /** Колонии игрока в порядке, заданном партией: распродажа обязана повторяться. */
    private List<PlanetEntity> sortedColonies(TurnContext context, PlayerEntity player) {
        return context.coloniesOf(player.getId()).stream()
                .sorted(GameOrder.PLANETS)
                .toList();
    }

    private Optional<PlayerEntity> owner(TurnContext context, UUID playerId) {
        return context.players().stream()
                .filter(player -> player.getId().equals(playerId))
                .findFirst();
    }
}
