package com.sddnw.server.service;

import com.sddnw.server.domain.entity.GalacticEffectEntity;
import com.sddnw.server.domain.enums.GalacticEvent;
import com.sddnw.server.repository.GalacticEffectRepository;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Действующие галактические события — п. 11.1 (22.10.2026, перенос событий MOO II, {@link GalacticEffectEntity}).
 * <p>
 * Читают их три места: рост населения (бум, чума), стройка (аномалия, блокада угря) и вылет флота (шторм). Внутри
 * хода — одной выборкой на ход ({@link TurnContext#galacticEffects}); вылет флота спрашивает шторм и вне хода, и
 * тоже не чаще раза на ход партии ({@link #fluxDelay}): ИИ отправляет за ход десятки флотов.
 */
@Service
public class GalacticEffects {

    private final GalacticEffectRepository repository;

    /** Шторм по партиям: ход, на который он посчитан, и до какого хода длится (0 — шторма нет). */
    private final Map<UUID, int[]> fluxByGame = new ConcurrentHashMap<>();

    public GalacticEffects(GalacticEffectRepository repository) {
        this.repository = repository;
    }

    /** Всё, что действует в партии на этом ходу. */
    public List<GalacticEffectEntity> active(TurnContext context) {
        return context.galacticEffects(() ->
                repository.findAllByGameIdAndActiveTrueOrderByStartTurnAscKindAsc(context.game().getId()));
    }

    /** Системы, колонии которых в этот ход не строят: аномалия и блокада угря. */
    public Set<UUID> frozenSystems(TurnContext context) {
        Set<UUID> frozen = new HashSet<>();
        for (GalacticEffectEntity effect : active(context)) {
            if ((effect.getKind() == GalacticEvent.SPACETIME_ANOMALY || effect.getKind() == GalacticEvent.EEL_BLOCKADE)
                    && effect.getStarSystemId() != null) {
                frozen.add(effect.getStarSystemId());
            }
        }
        return frozen;
    }

    /**
     * На сколько ходов шторм задерживает вылет, отданный в ход {@code turn}: флот уходит в прыжок, только когда
     * шторм стихнет. Ноль — шторма нет.
     */
    public int fluxDelay(UUID gameId, int turn) {
        int[] cached = fluxByGame.get(gameId);
        if (cached == null || cached[0] != turn) {
            int until = repository.findAllByGameIdAndKindAndActiveTrue(gameId, GalacticEvent.HYPERSPACE_FLUX).stream()
                    .mapToInt(GalacticEffectEntity::getEndTurn).max().orElse(0);
            cached = new int[] {turn, until};
            fluxByGame.put(gameId, cached);
        }
        return Math.max(0, cached[1] - turn);
    }

    /** Шторм начался или кончился посреди партии — забыть посчитанное. */
    public void forget(UUID gameId) {
        fluxByGame.remove(gameId);
    }
}
