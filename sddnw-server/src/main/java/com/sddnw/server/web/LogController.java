package com.sddnw.server.web;

import com.sddnw.server.dto.LogPageDto;
import com.sddnw.server.service.GameAccess;
import com.sddnw.server.service.LogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Журнал событий игрока — сцена «Журнал» (п. 10, 21.12.2026).
 * <p>
 * Читает участник партии — и ИДУЩЕЙ, и ЗАВЕРШЁННОЙ: журнал живёт ещё 3 дня после конца
 * партии, и пересмотр сыгранного с ходами и поиском — половина его смысла. Чужой журнал не
 * читается: в нём то, что игроку было видно по туману войны.
 * <p>
 * Отбор задаётся параметрами: {@code codes} — типы событий через запятую (фильтр «поиск по
 * типу»), {@code turn} — номер хода, {@code page} — страница по 10 ходов.
 */
@RestController
@RequestMapping("/api/games")
public class LogController {

    private final GameAccess gameAccess;
    private final LogService logs;

    public LogController(GameAccess gameAccess, LogService logs) {
        this.gameAccess = gameAccess;
        this.logs = logs;
    }

    @GetMapping("/{gameId}/log")
    public LogPageDto log(@PathVariable UUID gameId,
                          @AccessToken String accessToken,
                          @RequestParam(required = false) List<String> codes,
                          @RequestParam(required = false) Integer turn,
                          @RequestParam(required = false) Integer page) {
        UUID playerId = gameAccess.requireToken(gameId, accessToken);
        return logs.page(gameId, playerId, codes, turn, page);
    }
}
