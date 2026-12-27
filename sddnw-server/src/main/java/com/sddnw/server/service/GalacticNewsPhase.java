package com.sddnw.server.service;

import com.sddnw.server.domain.entity.EmpireHistoryEntity;
import com.sddnw.server.domain.entity.GameMilestoneEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.enums.GameStatus;
import com.sddnw.server.domain.enums.PlayerType;
import com.sddnw.server.repository.GameMilestoneRepository;
import com.sddnw.server.service.stub.TurnPhase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * Выпуск Галактических новостей (GNN) — сцена MOO II, решение хозяина проекта 22.10.2026; когда и о чём —
 * {@link GalacticNewsRules}.
 * <p>
 * Идёт ПОСЛЕДНЕЙ (порядок 22): после летописи (18) замер империй этого хода уже посчитан и лежит в самом ходе
 * ({@code EmpireInfoService.measuredRows}), а после глав (21) новости рассказывают о законченном ходе. Выпуск —
 * события хода с кодом {@code GNN} каждой империи: заставка ({@code turn.gnn.broadcast} — она же строка итогов),
 * рейтинг ({@code turn.gnn.ranking}: ось, затем пары «идентификатор империи — доля от первого») и заголовки
 * ({@code turn.gnn.*}); сцену из них собирает клиент.
 * <p>
 * <b>Заголовки — из летописи</b> ({@code game_milestone}) за отрезок выпуска: одна выборка раз в двадцать ходов.
 * Летопись пишется глазами человека («вам объявили войну»), поэтому новость пересказывает момент от третьего
 * лица: кто, кому, где. События только между империями ИИ в летопись не попадают, а значит, и в новости
 * (техдолг) — кроме роста крупнейшей империи, который считается по замеру всех.
 * <p>
 * Новости публичны: GNN в оригинале называет все империи галактики, знакомы ли они с вами или нет.
 */
@Service
public class GalacticNewsPhase implements TurnPhase {

    private static final Logger log = LoggerFactory.getLogger(GalacticNewsPhase.class);

    /** Код событий выпуска в отчёте хода. */
    public static final String CODE = "GNN";

    private final EmpireInfoService empireInfo;
    private final GameMilestoneRepository milestones;
    private final PlayerRoster playerRoster;

    public GalacticNewsPhase(EmpireInfoService empireInfo, GameMilestoneRepository milestones,
                             PlayerRoster playerRoster) {
        this.playerRoster = playerRoster;
        this.empireInfo = empireInfo;
        this.milestones = milestones;
    }

    @Override
    public Integer order() {
        return 22;
    }

    @Override
    public String name() {
        return "Галактические новости";
    }

    @Override
    public void apply(TurnContext context) {
        if (context.game().getStatus() != GameStatus.IN_PROGRESS) {
            return;
        }
        long seed = context.game().getSeed() == null ? 0L : context.game().getSeed();
        int turn = context.turn();
        if (!GalacticNewsRules.airs(seed, turn)) {
            return;
        }
        List<PlayerEntity> empires = context.players().stream()
                .filter(player -> player.getPlayerType() != PlayerType.MONSTER)
                .toList();
        if (empires.size() < 2) {
            return;
        }
        Map<UUID, PlayerEntity> byId = new HashMap<>();
        empires.forEach(player -> byId.put(player.getId(), player));
        List<EmpireHistoryEntity> rows = empireInfo.measuredRows(context).stream()
                .filter(row -> byId.containsKey(row.getPlayerId()))
                .toList();

        GalacticNewsRules.Ranking axis = GalacticNewsRules.ranking(seed, turn);
        List<String> ranking = new ArrayList<>();
        ranking.add(axis.name());
        for (GalacticNewsRules.Place place : GalacticNewsRules.rank(rows.stream()
                .map(row -> new GalacticNewsRules.Entry(row.getPlayerId(), valueOf(axis).applyAsLong(row),
                        byId.get(row.getPlayerId()).getSlot()))
                .toList())) {
            // Империя — идентификатором, а не именем: хранимое имя ИИ английское, а клиент знает империи по
            // переведённым именам и цветам своего списка игроков.
            ranking.add(place.playerId().toString());
            ranking.add(String.valueOf(place.percentOfLeader()));
        }

        List<Headline> headlines = byRace(headlines(context, byId, rows, turn), context.players());
        String opening = String.valueOf(GalacticNewsRules.opening(seed, turn));
        for (PlayerEntity player : empires) {
            if (player.getPlayerType() != PlayerType.HUMAN) {
                continue;
            }
            context.report().add(player.getId(), CODE, "turn.gnn.broadcast", List.of(opening), null, null);
            context.report().add(player.getId(), CODE, "turn.gnn.ranking", ranking, null, null);
            for (Headline headline : headlines) {
                context.report().add(player.getId(), CODE, headline.key(), headline.args(), null, null);
            }
        }
        log.info("Партия {}, ход {}: выпуск GNN — рейтинг {}, заголовков {}",
                context.game().getId(), turn, axis, headlines.size());
    }

    /**
     * Все империи — названием расы (23.10.2026, жалоба хозяина проекта): летопись хранит имена ИГРОКОВ, и у ИИ это
     * название его расы, а у человека — его собственное имя; в выпуске одни стояли расами, другой — игроком. GNN
     * говорит о расах, как в оригинале, поэтому имя игрока в заголовке меняется на название его расы (своё имя расы,
     * а нет — имя готовой расы из справочника).
     */
    private List<Headline> byRace(List<Headline> headlines, List<PlayerEntity> players) {
        Map<String, String> races = playerRoster.raceNames();
        Map<String, String> alias = new java.util.HashMap<>();
        for (PlayerEntity player : players) {
            String race = player.getRaceName() != null ? player.getRaceName() : races.get(player.getRaceCode());
            if (player.getName() != null && race != null) {
                alias.put(player.getName(), race);
            }
        }
        return headlines.stream()
                .map(headline -> new Headline(headline.key(),
                        headline.args().stream().map(arg -> alias.getOrDefault(arg, arg)).toList(),
                        headline.weight(), headline.turn()))
                .toList();
    }

    private static ToLongFunction<EmpireHistoryEntity> valueOf(GalacticNewsRules.Ranking axis) {
        return switch (axis) {
            case PRODUCTION -> row -> nz(row.getProduction());
            case POPULATION -> row -> nz(row.getPopulationK());
            case TECHNOLOGY -> row -> nz(row.getTechnologies());
            case FLEET -> row -> nz(row.getFleetPower());
        };
    }

    private static long nz(Integer value) {
        return value == null ? 0 : value;
    }

    /** Заголовок выпуска: ключ словаря и подстановки строками. */
    record Headline(String key, List<String> args, int weight, int turn) {
    }

    /**
     * Заголовки за отрезок — не больше {@link GalacticNewsRules#HEADLINES}: важнейшие, а среди равных — свежие.
     * Вес — тот же порядок, что у историй летописи ({@code StoryRules}): падение империи громче войны, война —
     * громче мира. Одно событие видят оба участника, и в летописи оно лежит у каждого — новость о нём одна.
     */
    private List<Headline> headlines(TurnContext context, Map<UUID, PlayerEntity> byId,
                                     List<EmpireHistoryEntity> rows, int turn) {
        int since = turn - GalacticNewsRules.BLOCK + 1;
        List<Headline> found = new ArrayList<>();
        Set<String> told = new LinkedHashSet<>();
        for (GameMilestoneEntity row : milestones.findAllByGameIdOrderByTurnAscPlayerIdAscKindAsc(context.game().getId())) {
            if (row.getTurn() == null || row.getTurn() < since) {
                continue;
            }
            PlayerEntity witness = byId.get(row.getPlayerId());
            String who = witness == null ? "" : witness.getName();
            List<String> args = row.getArgs() == null ? List.of() : row.getArgs();
            String first = args.isEmpty() ? "" : args.get(0);
            Headline headline = switch (row.getKind()) {
                case MilestoneService.EMPIRE_FALLEN -> new Headline("turn.gnn.fallen", List.of(first), 9, row.getTurn());
                case MilestoneService.GUARDIANS -> new Headline("turn.gnn.orion", List.of(who), 8, row.getTurn());
                case MilestoneService.WAR -> "turn.diplomacy.warDeclared".equals(row.getMessageKey())
                        ? new Headline("turn.gnn.war", List.of(first, who), 6, row.getTurn()) : null;
                case MilestoneService.COLONY_LOST -> "turn.invasion.colonyLostBy".equals(row.getMessageKey()) && args.size() >= 2
                        ? new Headline("turn.gnn.conquest", List.of(first, args.get(1), who), 5, row.getTurn()) : null;
                case MilestoneService.MONSTER_SLAIN -> args.size() >= 2
                        ? new Headline("turn.gnn.monster", List.of(first, args.get(1), who), 5, row.getTurn()) : null;
                case MilestoneService.PEACE -> new Headline("turn.gnn.peace", List.of(first, who), 4, row.getTurn());
                default -> null;
            };
            // Войну и мир видят оба участника — новость одна, как бы её ни записали стороны.
            if (headline != null && told.add(headline.key() + "|" + String.join("|", sortedPair(headline)))) {
                found.add(headline);
            }
        }
        found.sort(Comparator.comparingInt(Headline::weight).reversed().thenComparing(Comparator.comparingInt(Headline::turn).reversed()));
        List<Headline> chosen = new ArrayList<>(found.subList(0, Math.min(GalacticNewsRules.HEADLINES, found.size())));
        // Крупнейшая империя — строка оригинала («…controls N star systems, more than any other Empire»): по замеру
        // всех империй, и ИИ тоже. Только если первая единолично — у равных «больше всех» нет.
        if (chosen.size() < GalacticNewsRules.HEADLINES && rows.size() >= 2) {
            List<EmpireHistoryEntity> bySize = new ArrayList<>(rows);
            bySize.sort(Comparator.comparingInt((EmpireHistoryEntity row) -> nzi(row.getColonies())).reversed()
                    .thenComparingInt(row -> byId.get(row.getPlayerId()).getSlot()));
            int top = nzi(bySize.get(0).getColonies());
            if (top > 0 && top > nzi(bySize.get(1).getColonies())) {
                chosen.add(new Headline("turn.gnn.grown",
                        List.of(byId.get(bySize.get(0).getPlayerId()).getName(), String.valueOf(top)), 3, turn));
            }
        }
        return chosen;
    }

    /** Ключ одинаковой новости: у войны и мира стороны в любом порядке — одна пара. */
    private static List<String> sortedPair(Headline headline) {
        if (headline.key().equals("turn.gnn.war") || headline.key().equals("turn.gnn.peace")) {
            return headline.args().stream().sorted().toList();
        }
        return headline.args();
    }

    private static int nzi(Integer value) {
        return value == null ? 0 : value;
    }
}
