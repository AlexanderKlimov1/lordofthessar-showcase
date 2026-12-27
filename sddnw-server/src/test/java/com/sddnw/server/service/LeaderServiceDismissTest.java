package com.sddnw.server.service;

import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerLeaderEntity;
import com.sddnw.server.domain.enums.LeaderKind;
import com.sddnw.server.domain.enums.LeaderState;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.PlayerLeaderRepository;
import com.sddnw.server.repository.PlayerRepository;
import com.sddnw.server.repository.StarSystemRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Срок предложения и отказ — п. 6 (решение хозяина проекта 07.12.2026): лидер, на
 * которого махнули рукой, всё равно доступен для найма тридцать ходов с появления.
 * Прежде отказ убивал предложение на месте, и передумавший игрок лидера больше
 * не находил.
 */
class LeaderServiceDismissTest {

    private final UUID owner = UUID.randomUUID();
    private final PlayerLeaderRepository leaders = mock(PlayerLeaderRepository.class);
    private final PlayerRepository playersRepo = mock(PlayerRepository.class);
    private final LeaderService service = new LeaderService(
            mock(Messages.class), mock(LeaderCatalog.class), new LeaderRules(),
            leaders, playersRepo, mock(StarSystemRepository.class),
            mock(FleetRepository.class), mock(RaceService.class),
            mock(ResearchService.class), mock(EmpireActivityService.class));

    @Test
    @DisplayName("Отказ не прогоняет предложение: лидер остаётся ждать найма")
    void refusingKeepsOffer() {
        PlayerLeaderEntity row = offer(70);
        when(leaders.findById(row.getId())).thenReturn(Optional.of(row));

        service.dismiss(player(), row.getId());

        assertThat(row.getState()).isEqualTo(LeaderState.OFFERED);
        // И в базу ничего не писали: отказ — это «не сейчас», состояние не менялось.
        verify(leaders, never()).save(any(PlayerLeaderEntity.class));
    }

    @Test
    @DisplayName("Уволить можно только служащего: место рода освобождается")
    void firingReleasesServing() {
        PlayerLeaderEntity row = offer(70);
        row.setState(LeaderState.HIRED);
        row.setStarSystemId(UUID.randomUUID());
        when(leaders.findById(row.getId())).thenReturn(Optional.of(row));

        service.dismiss(player(), row.getId());

        assertThat(row.getState()).isEqualTo(LeaderState.DISMISSED);
        assertThat(row.getStarSystemId()).isNull();
    }

    @Test
    @DisplayName("Предложение ждёт тридцать ходов и уходит только на тридцать первый")
    void offerWaitsItsThirtyTurns() {
        PlayerLeaderEntity row = offer(70);
        PlayerEntity player = player();
        when(leaders.findAllByPlayerIdIn(anyCollection())).thenReturn(List.of(row));

        // Игрок в списке «без столицы», чтобы фаза не заводила новых предложений:
        // здесь проверяется срок, а не жребий.
        service.advance(List.of(player), 99, Map.of(), 1L, Set.of(owner),
                new ArrayList<>(), Map.of());
        assertThat(row.getState())
                .as("на 29-м ходу ожидания предложение ещё живо")
                .isEqualTo(LeaderState.OFFERED);

        service.advance(List.of(player), 100, Map.of(), 1L, Set.of(owner),
                new ArrayList<>(), Map.of());
        assertThat(row.getState())
                .as("на 30-м ходу ожидания предложение уходит")
                .isEqualTo(LeaderState.DISMISSED);
    }

    private PlayerLeaderEntity offer(Integer offeredTurn) {
        PlayerLeaderEntity row = new PlayerLeaderEntity();
        row.setId(UUID.randomUUID());
        row.setPlayerId(owner);
        row.setLeaderCode("kirsus");
        row.setKind(LeaderKind.COLONY);
        row.setState(LeaderState.OFFERED);
        row.setExperience(0);
        row.setOfferedTurn(offeredTurn);
        return row;
    }

    private PlayerEntity player() {
        PlayerEntity player = new PlayerEntity();
        player.setId(owner);
        player.setName("Империя");
        player.setSlot(0);
        return player;
    }
}
