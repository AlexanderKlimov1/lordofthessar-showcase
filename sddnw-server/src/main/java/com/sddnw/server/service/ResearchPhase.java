package com.sddnw.server.service;

import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.enums.PlayerType;
import com.sddnw.server.domain.entity.DiplomacyRelationEntity;
import com.sddnw.server.domain.enums.DiplomacyStance;
import com.sddnw.server.repository.DiplomacyRelationRepository;
import com.sddnw.server.dto.AcquiredTechnologyDto;
import com.sddnw.server.service.stub.TurnPhase;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.UUID;
import java.util.Set;
import java.util.Random;

/**
 * Фаза исследований в конце хода — п. 9.
 * <p>
 * В MOO II порядок хода такой: население, доход очков, постройки, перевозки, завершение
 * исследований. Фаза делает два последних шага для исследований: начисляет игроку доход
 * очков и проверяет прорыв — поэтому доход текущего хода участвует в прорыве этого же хода.
 * <p>
 * <b>За ИИ цель выбирает сама фаза</b> — {@link ResearchService#autoChoose}: у него нет
 * экрана исследований, а без цели доход очков пропадает и империя навсегда остаётся с тем,
 * с чем начала. Выбор делается перед начислением очков, поэтому доход этого же хода уже
 * идёт в новую цель — иначе после каждого прорыва ИИ терял бы ход впустую.
 * <p>
 * Людям цель выбирают экраном: он сам открывается после прорыва (п. 9). Но если игрок
 * закончил ход, так и не выбрав, наука продолжает раздел последнего прорыва следующим
 * уровнем ({@link ResearchService#keepSection}, 30.09.2026) — прежде очки такого хода
 * пропадали целиком. Выбор при этом остаётся за игроком: сменить цель можно в любой ход.
 */
@Service
public class ResearchPhase implements TurnPhase {

    private final ResearchService researchService;
    private final AiEmpireService aiEmpireService;
    private final DiplomacyRelationRepository relationRepository;
    private final SpecialStarReward specialStarReward;
    /** Кто из людей ушёл из-за стола — его империю ведёт ИИ (backlog-promo, пункт 11). */
    private final PresenceService presence;
    /** Цель науки, выбранная ИИ за ушедшего, — в его журнал (field-backlog, пункт 112). */
    private final StewardService steward;
    /** Разведлаборатории флотов приносят очки исследований (п. 8, п. 9). */
    private final FleetService fleetService;
    /** Активные порядки стройки колоний — здания, открытые прорывом (22.10.2026). */
    private final ColonyService colonyService;

    public ResearchPhase(ResearchService researchService,
                         AiEmpireService aiEmpireService,
                         DiplomacyRelationRepository relationRepository,
                         SpecialStarReward specialStarReward,
                         PresenceService presence,
                         StewardService steward,
                         FleetService fleetService,
                         ColonyService colonyService) {
        this.colonyService = colonyService;
        this.fleetService = fleetService;
        this.presence = presence;
        this.steward = steward;
        this.researchService = researchService;
        this.aiEmpireService = aiEmpireService;
        this.relationRepository = relationRepository;
        this.specialStarReward = specialStarReward;
    }

    @Override
    public Integer order() {
        return 10;
    }

    @Override
    public String name() {
        return "Исследования";
    }

    @Override
    public void apply(TurnContext context) {
        // Клад особой звезды — п. 4.2.1: наследие Стражей это тоже технологии, и место им
        // здесь. Фаза идёт после производства и хода ИИ, поэтому колония, основанная этим
        // же ходом, уже видна.
        specialStarReward.apply(context);

        // Воюющие империи спрашиваются одной выборкой на партию: список нужд ИИ зависит от
        // войны (десант в мирной галактике не нужен), а выборка «на игрока» внутри
        // посчитанного хода стоит дороже, чем кажется.
        List<DiplomacyRelationEntity> wars = relationRepository
                .findAllByPlayerIdIn(context.players().stream().map(PlayerEntity::getId).toList())
                .stream()
                .filter(relation -> relation.getStance() == DiplomacyStance.WAR)
                .toList();
        Set<UUID> atWar = wars.stream()
                .map(DiplomacyRelationEntity::getPlayerId)
                .collect(Collectors.toSet());
        // Увиденное у врагов — для ответа на их оружие (гаусс против ракет, торпеды против щитов, журнал, пункт 31);
        // одной выборкой на партию и только когда кто-то воюет.
        java.util.Map<UUID, java.util.Map<UUID, Set<String>>> observed = wars.isEmpty()
                ? java.util.Map.of()
                : aiEmpireService.observedInGame(context.game().getId());

        // Разведлаборатории всех империй — одной выборкой на партию (п. 8, п. 9).
        java.util.Map<UUID, Integer> scoutLabs = fleetService.scoutLabPoints(context.game().getId());

        for (PlayerEntity player : context.players()) {
            Random random = random(context.game(), player);
            // За ушедшего человека цель выбирает ИИ — пункт 11 backlog-promo.
            if (Boolean.TRUE.equals(presence.aiDriven(player))) {
                // Наука ИИ идёт сперва на то, чего империи не хватает для её же замысла
                // (расселение, застава, десант), и только потом на вкус правителя — п. 15.
                Set<String> known = context.colonyContext().technologiesByOwner()
                        .getOrDefault(player.getId(), Set.of());
                // В партии, где побеждает удержание Wardenhold, нужна ещё и дальность до
                // центра галактики (backlog-promo, пункт 3).
                // Хозяйство колоний просит своё (андроиды, терраформирование — п. 4.1) после основных нужд.
                List<String> wanted = new ArrayList<>(aiEmpireService.wantedTechnologies(known, atWar.contains(player.getId()),
                        context.game().getWardenholdVictory(),
                        aiEmpireService.armsRace(player.getAiPersonality(), atWar.contains(player.getId()))));
                java.util.Map<UUID, Set<String>> seenByMe = observed.getOrDefault(player.getId(), java.util.Map.of());
                wanted.addAll(aiEmpireService.counterTechnologies(known, wars.stream()
                        .filter(relation -> relation.getPlayerId().equals(player.getId()))
                        .map(relation -> seenByMe.getOrDefault(relation.getOtherPlayerId(), Set.of()))
                        .toList()));
                wanted.addAll(aiEmpireService.colonyTechnologies(context, player, known));
                Boolean chose = researchService.autoChoose(player, random, wanted);
                if (Boolean.TRUE.equals(chose) && player.getPlayerType() == com.sddnw.server.domain.enums.PlayerType.HUMAN
                        && player.getResearchOptionCode() != null) {
                    steward.record(context.game().getId(), player.getId(), context.turn(),
                            new MessageKey("steward.research", CatalogTexts.tech(player.getResearchOptionCode())));
                }
            } else {
                // Человек не выбрал цель после прорыва — наука идёт дальше по прежнему
                // разделу, а не пропадает (п. 9, ResearchService.keepSection).
                researchService.keepSection(player, random);
            }
            // Колонии и их контекст берутся из хода: своя выборка на игрока стоила
            // дороже самой фазы — см. ResearchService.researchPerTurn.
            List<AcquiredTechnologyDto> gained = researchService.advance(
                    player, context.turn(), random, context.colonies(), context.colonyContext(),
                    scoutLabs.getOrDefault(player.getId(), 0));
            for (AcquiredTechnologyDto technology : gained) {
                context.report().add(player.getId(), "RESEARCH",
                        new MessageKey("turn.research.done",
                                CatalogTexts.tech(technology.optionCode())));
            }
            if (!gained.isEmpty()) {
                orderResearched(context, player, gained);
            }
        }
    }

    /**
     * Здания, открытые прорывом, — в активные порядки стройки колоний игрока (22.10.2026, решение
     * хозяина проекта; правило — {@link ColonyService#orderResearched}). Колонии и постройки — из
     * контекста хода; меняется только очередь колонии, и контекст хода её не держит.
     */
    private void orderResearched(TurnContext context, PlayerEntity player, List<AcquiredTechnologyDto> gained) {
        Set<String> researched = gained.stream().map(AcquiredTechnologyDto::optionCode).collect(Collectors.toSet());
        for (com.sddnw.server.domain.entity.PlanetEntity colony : context.coloniesOf(player.getId())) {
            Set<String> built = context.colonyContext().buildings(colony).stream()
                    .map(com.sddnw.server.domain.Building::code)
                    .collect(Collectors.toSet());
            for (String code : colonyService.orderResearched(colony, researched,
                    context.colonyContext().catalog(), built)) {
                context.report().add(player.getId(), "BUILD_QUEUE",
                        new MessageKey("turn.build.orderResearched", colony.getName(), CatalogTexts.building(code)),
                        context.systemOf(colony), colony.getId());
            }
        }
    }

    /**
     * Прорыв случаен, но партия должна считаться одинаково при повторной загрузке того же
     * сохранения, поэтому генератор берёт зерно от партии, хода и слота игрока, а не от
     * общего источника случайности.
     */
    private Random random(GameEntity game, PlayerEntity player) {
        return new Random(game.getSeed() * 31L + game.getTurn() * 17L + player.getSlot());
    }
}
