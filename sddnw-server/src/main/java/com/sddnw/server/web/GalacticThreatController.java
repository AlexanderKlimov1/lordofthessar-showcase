package com.sddnw.server.web;

import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.dto.MonsterThreatDto;
import com.sddnw.server.service.GalacticEventService;
import com.sddnw.server.service.GameAccess;
import com.sddnw.server.service.Messages;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Чудища налёта на подлёте к колониям игрока и откуп от дракона — п. 11.1 (23.10.2026, журнал, пункт 45).
 */
@RestController
@RequestMapping("/api/games/{gameId}/galactic/threats")
public class GalacticThreatController {

    private final GalacticEventService galacticEventService;
    private final GameAccess gameAccess;
    private final Messages messages;

    public GalacticThreatController(GalacticEventService galacticEventService, GameAccess gameAccess,
                                    Messages messages) {
        this.galacticEventService = galacticEventService;
        this.gameAccess = gameAccess;
        this.messages = messages;
    }

    /** Кто идёт на колонии игрока и через сколько ходов придёт. */
    @GetMapping
    public List<MonsterThreatDto> threats(@PathVariable UUID gameId, @AccessToken String accessToken) {
        GameEntity game = gameAccess.requireGame(gameId);
        PlayerEntity player = gameAccess.requirePlayer(game, accessToken);
        return galacticEventService.threats(player, game.getTurn(), messages::label);
    }

    /** Откупиться от дракона на подлёте: 500 gc из казны, и он улетает. Ответ — что ещё идёт на колонии. */
    @PostMapping("/{effectId}/bribe")
    public List<MonsterThreatDto> bribe(@PathVariable UUID gameId, @PathVariable UUID effectId,
                                        @AccessToken String accessToken) {
        PlayerEntity player = gameAccess.requirePlayerOfRunningGame(gameId, accessToken);
        galacticEventService.bribe(player, effectId);
        // Ход — у партии из выборки, а не по ленивой ссылке игрока: вне транзакции она не читается.
        return galacticEventService.threats(player, gameAccess.requireGame(gameId).getTurn(), messages::label);
    }
}
