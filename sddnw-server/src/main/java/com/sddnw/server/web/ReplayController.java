package com.sddnw.server.web;

import com.sddnw.server.dto.CreateGameResponse;
import com.sddnw.server.dto.ReplayImportDto;
import com.sddnw.server.dto.ReplayLoadRequest;
import com.sddnw.server.service.AccountService;
import com.sddnw.server.service.GameAccess;
import com.sddnw.server.service.GameService;
import com.sddnw.server.service.ReplayService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Реплей партии — снапшоки ходов, файл на локальную машину и подъём с любого хода
 * (п. 10, 21.12.2026, требование хозяина проекта).
 * <p>
 * Скачивает УЧАСТНИК партии — в реплее его туман войны и журнал; чужой реплей игроку не
 * нужен и не отдаётся. Импорт и подъём — зарегистрированной записи, как загрузку
 * сохранения: файл мог быть перекачан с одной машины на другую.
 */
@RestController
public class ReplayController {

    private final ReplayService replays;
    private final GameService gameService;
    private final GameAccess gameAccess;
    private final AccountService accountService;

    public ReplayController(ReplayService replays, GameService gameService,
                            GameAccess gameAccess, AccountService accountService) {
        this.replays = replays;
        this.gameService = gameService;
        this.gameAccess = gameAccess;
        this.accountService = accountService;
    }

    /** Ходы реплея партии — по ним кнопка «Скачать реплей» решает, есть ли что скачивать. */
    @GetMapping("/api/games/{gameId}/replay")
    public Map<String, Object> replay(@PathVariable UUID gameId, @AccessToken String accessToken) {
        gameAccess.requireToken(gameId, accessToken);
        List<Integer> turns = replays.turns(gameId);
        return Map.of("available", !turns.isEmpty(), "turns", turns);
    }

    /** Файл реплея — ZIP на локальную машину: снапшоки ходов и журнал (п. 10). */
    @GetMapping("/api/games/{gameId}/replay/file")
    public ResponseEntity<byte[]> replayFile(@PathVariable UUID gameId,
                                              @AccessToken String accessToken) throws IOException {
        // Скачивает участник: в реплее его туман войны, его журнал.
        var game = gameAccess.requireGame(gameId);
        gameAccess.requirePlayer(game, accessToken);
        byte[] file = replays.exportFile(game);
        /*
          Имя файла — из названия партии, и русские буквы здесь законны: Content-Disposition
          несёт его дважды — UTF-8 для современных браузеров и ASCII-фолбэк для прочих.
        */
        String name = game.getName();
        String ascii = name.replaceAll("[^A-Za-z0-9._ -]", "_");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"%s-replay.zip\"; filename*=UTF-8''%s-replay.zip"
                                .formatted(ascii, java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8)))
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(file);
    }

    /**
     * Импорт файла реплея: он хранится на сервере до выбора хода. Приём — телом запроса,
     * без multipart: файл один, и адресов его два — список ходов и подъём.
     */
    @PostMapping("/api/replays/import")
    public ReplayImportDto importReplay(@RequestBody byte[] file,
                                        @AccountToken String accountToken) throws IOException {
        accountService.requireRegistered(accountToken);
        return replays.importFile(file);
    }

    /** Импортированные файлы — окно выбора реплея. */
    @GetMapping("/api/replays")
    public List<ReplayImportDto> imported(@AccountToken String accountToken) throws IOException {
        accountService.require(accountToken);
        return replays.imported();
    }

    /** Подъём партии из реплея — с выбранного хода (п. 10). */
    @PostMapping("/api/replays/{replayId}/load")
    public CreateGameResponse loadReplay(@PathVariable UUID replayId,
                                         @jakarta.validation.Valid @RequestBody ReplayLoadRequest request,
                                         @AccountToken String accountToken) {
        // Восстановившего узнаёт запись, а не пропуск из тела: пропуск слота — ключ партии,
        // реплей же поднимает тот, кто его принёс, — как файл сейва.
        return gameService.loadReplay(replayId, request.turn(),
                accountService.requireRegistered(accountToken).getId());
    }
}
