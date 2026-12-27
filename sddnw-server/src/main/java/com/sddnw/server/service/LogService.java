package com.sddnw.server.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sddnw.server.domain.entity.PlayerLogEntity;
import com.sddnw.server.dto.LogPageDto;
import com.sddnw.server.dto.TurnEventDto;
import com.sddnw.server.repository.GameRepository;
import com.sddnw.server.repository.PlayerLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Журнал событий игрока — сцена «Журнал» (п. 10, 21.12.2026, требование хозяина проекта).
 * <p>
 * Отчёт хода живёт один ход; журнал копит события по ходам за всю партию. События лежат
 * ключами с подстановками — тем же форматом, что и отчёт, — и собираются в строки при
 * чтении, на языке запроса: журнал один, а читают его по-русски и по-английски.
 * <p>
 * Отбор — тип события и номер хода; страница — 10 ходов от свежих к старым. Ходы выбираются
 * списком (их сотни), события — только ходов страницы: страница читается одним запросом
 * независимо от длины партии.
 */
@Service
public class LogService {

    /** Сколько ходов на странице — столько задал хозяин проекта (п. 10). */
    private static final int TURNS_PER_PAGE = 10;

    private final PlayerLogRepository playerLogRepository;
    private final GameRepository gameRepository;
    private final Messages messages;
    private final CatalogTexts catalogTexts;
    private final ObjectMapper objectMapper;

    public LogService(PlayerLogRepository playerLogRepository, GameRepository gameRepository,
                      Messages messages, CatalogTexts catalogTexts, ObjectMapper objectMapper) {
        this.playerLogRepository = playerLogRepository;
        this.gameRepository = gameRepository;
        this.messages = messages;
        this.catalogTexts = catalogTexts;
        this.objectMapper = objectMapper;
    }

    /** Страница журнала: отбор по типам и ходу, страницы по 10 ходов от свежих к старым. */
    @Transactional(readOnly = true)
    public LogPageDto page(UUID gameId, UUID playerId, List<String> codes, Integer turn, Integer page) {
        List<Integer> turns = turns(gameId, playerId, codes, turn);
        int totalPages = Math.max(1, (turns.size() + TURNS_PER_PAGE - 1) / TURNS_PER_PAGE);
        // Запрос за краями поджимается к ближайшей странице: после фильтрации страниц
        // становится меньше, и прежний номер мог остаться за краем.
        int at = Math.max(0, Math.min(page == null ? 0 : page, totalPages - 1));
        List<Integer> pageTurns = turns.subList(at * TURNS_PER_PAGE,
                Math.min((at + 1) * TURNS_PER_PAGE, turns.size()));
        List<LogPageDto.LogTurn> shown = pageTurns.isEmpty()
                ? List.of()
                : turnsOf(gameId, playerId, pageTurns, codes);
        return new LogPageDto(at, totalPages, shown, playerLogRepository.codes(gameId, playerId));
    }

    /** Ходы отбора: с фильтром по типам и, если назван, — только названный ход. */
    private List<Integer> turns(UUID gameId, UUID playerId, List<String> codes, Integer turn) {
        List<Integer> turns = codes == null || codes.isEmpty()
                ? playerLogRepository.turns(gameId, playerId)
                : playerLogRepository.turnsOfCodes(gameId, playerId, codes);
        if (turn == null) {
            return turns;
        }
        // Номер хода — это прыжок к нему: ходы с событиями отбора остаются, прочие гаснут.
        return turns.contains(turn) ? List.of(turn) : List.of();
    }

    /** Ходы страницы с событиями: группировка по ходу, строки на языке запроса. */
    private List<LogPageDto.LogTurn> turnsOf(UUID gameId, UUID playerId, List<Integer> pageTurns,
                                             List<String> codes) {
        Set<String> filter = codes == null || codes.isEmpty() ? null : Set.copyOf(codes);
        List<PlayerLogEntity> rows = playerLogRepository
                .findByGameIdAndPlayerIdAndTurnInOrderByTurnDescSeqAsc(gameId, playerId, pageTurns);
        Map<Integer, List<TurnEventDto>> byTurn = new LinkedHashMap<>();
        for (int turn : pageTurns) {
            byTurn.put(turn, new ArrayList<>());
        }
        for (PlayerLogEntity row : rows) {
            if (filter != null && !filter.contains(row.getCode())) {
                continue;
            }
            byTurn.get(row.getTurn()).add(shown(row));
        }
        List<LogPageDto.LogTurn> out = new ArrayList<>();
        for (int turn : pageTurns) {
            out.add(new LogPageDto.LogTurn(turn, byTurn.get(turn)));
        }
        return out;
    }

    /**
     * Уборка истории: журнал партии живёт 3 дня после её ЗАВЕРШЕНИЯ (п. 10, решение хозяина
     * проекта). Копить дольше нечего — пересмотр сыгранного и выгрузка реплея укладываются в
     * окно, а при сотне партий в день база копила бы миллионы строк в сутки. Вызов — из
     * {@code LogRetentionService}, отдельным бином: {@code @Transactional} работает через
     * прокси Spring, и расписание зовёт уборку через него.
     */
    @Transactional
    public int purgeFinished(OffsetDateTime cutoff) {
        int removed = 0;
        for (UUID gameId : gameRepository.findFinishedWithLogBefore(cutoff)) {
            removed += playerLogRepository.deleteByGameId(gameId);
        }
        return removed;
    }

    /** Строка журнала: ключ и подстановки превращаются в текст здесь, на языке читателя. */
    private TurnEventDto shown(PlayerLogEntity row) {
        List<String> args = deserialize(row.getArgs());
        List<String> named = args.stream().map(catalogTexts::resolve).toList();
        TurnEventDto event = TurnEventDto.stored(row.getCode(), row.getMsgKey(), args,
                row.getSystemId(), row.getPlanetId());
        return event.shown(messages.event(row.getMsgKey(), named),
                MilestoneService.success(row.getMsgKey()));
    }

    private List<String> deserialize(String args) {
        if (args == null || args.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(args, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException failure) {
            return List.of();
        }
    }
}
