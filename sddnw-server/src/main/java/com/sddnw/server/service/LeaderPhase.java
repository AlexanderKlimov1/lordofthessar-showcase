package com.sddnw.server.service;

import com.sddnw.server.domain.RaceEffects;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.service.stub.TurnPhase;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

/**
 * Фаза лидеров в конце хода — п. 6: жалованье, опыт и новые предложения службы.
 * <p>
 * Идёт <b>после производства и до исследований</b>: жалованье платится из той же казны,
 * что пополнило производство, а прибавка «Исследователя» должна попасть в очки этого же
 * хода. Появление новых лидеров — здесь же: событие идёт в отчёт хода, иначе игрок узнал
 * бы о предложении, только заглянув на экран лидеров, и двадцать пять ходов ожидания истекли
 * бы сами собой.
 * <p>
 * Казна может уйти в минус: в MOO II жалованье платится и тогда, когда платить нечем, —
 * долг ложится на империю, а не отменяет службу.
 */
@Service
public class LeaderPhase implements TurnPhase {

    private final LeaderService leaderService;
    private final RaceService raceService;
    private final ColonyService colonyService;

    public LeaderPhase(LeaderService leaderService, RaceService raceService, ColonyService colonyService) {
        this.leaderService = leaderService;
        this.colonyService = colonyService;
        this.raceService = raceService;
    }

    @Override
    public Integer order() {
        return 9;
    }

    @Override
    public String name() {
        return "Лидеры";
    }

    @Override
    public void apply(TurnContext context) {
        Map<UUID, RaceEffects> races = raceService.effectsByPlayer(
                context.players().stream().map(PlayerEntity::getId).toList());
        // Без столицы новые лидеры не приходят — п. 6, п. 10.1: «no new leaders will appear
        // until you build a new Capitol». Нанятые служат дальше.
        java.util.Set<UUID> withoutCapitol = context.players().stream()
                .map(PlayerEntity::getId)
                .filter(id -> Boolean.TRUE.equals(context.colonyContext().capitolLost(id)))
                .collect(java.util.stream.Collectors.toSet());
        java.util.List<com.sddnw.server.domain.entity.PlayerLeaderEntity> offered = new java.util.ArrayList<>();
        // Доход колоний — тем же счётом, что у производства: по нему лидеры приходят по карману (LeaderRules.affordable).
        Map<UUID, Integer> incomes = new java.util.HashMap<>();
        for (var planet : context.colonies()) {
            incomes.merge(planet.getOwnerPlayerId(), colonyService.income(planet, context.colonyContext()), Integer::sum);
        }
        Map<UUID, Integer> money = leaderService.advance(context.players(), context.turn(), races,
                context.game().getSeed(), withoutCapitol, offered, incomes);
        // Лидер, предложивший службу, — окном «X предлагает свои услуги за N gc» с «Нанять» и «Отказать», как в
        // MOO II (22.10.2026, решение хозяина проекта): прежде предложение появлялось молча, и его не замечали.
        for (var row : offered) {
            context.report().add(row.getPlayerId(), "LEADERS", new MessageKey("turn.leaders.offer",
                    row.getId().toString(), CatalogTexts.leader(row.getLeaderCode()), row.getHireCost()));
        }

        for (PlayerEntity player : context.players()) {
            Integer balance = money.getOrDefault(player.getId(), 0);
            if (balance == 0) {
                continue;
            }
            player.setCredits(player.getCredits() + balance);
            context.report().add(player.getId(), "LEADERS", balance > 0
                    ? new MessageKey("turn.leaders.income", balance)
                    : new MessageKey("turn.leaders.salary", -balance));
        }
    }
}
