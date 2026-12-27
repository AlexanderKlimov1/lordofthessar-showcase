package com.sddnw.server.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * Срок жизни журнала и реплея партии — 3 дня после завершения (п. 10, 21.12.2026,
 * требование хозяина проекта).
 * <p>
 * Раз в час, а не раз в сутки: партия может закончиться в любой момент, и при сотне партий
 * в день суточное окно держало бы лишние сутки миллионов строк. Отдельный бин, а не метод
 * журнала: {@code @Scheduled} и {@code @Transactional} живут каждый за своим прокси Spring
 * (грабли из правила проекта — соседний метод своего бина транзакцию не передаёт).
 * <p>
 * Убираются вместе: строки журнала из базы, папки снапшоков ходов на диске и импортированные
 * файлы реплеев — срок у всех один, и живая партия не тронута, как бы долго ни шла.
 */
@Service
public class LogRetentionService {

    private static final Logger log = LoggerFactory.getLogger(LogRetentionService.class);

    /** Сколько дней после завершения партии живёт её журнал и реплей. */
    private static final int DAYS_AFTER_FINISH = 3;

    private final LogService logs;
    private final GameSaveService saves;
    private final ReplayService replays;

    public LogRetentionService(LogService logs, GameSaveService saves, ReplayService replays) {
        this.logs = logs;
        this.saves = saves;
        this.replays = replays;
    }

    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    public void purge() {
        OffsetDateTime cutoffTurn = OffsetDateTime.now().minusDays(DAYS_AFTER_FINISH);
        int removed = logs.purgeFinished(cutoffTurn);
        if (removed > 0) {
            log.info("Уборка журнала: {} строк — партии, завершившиеся {} дн. назад и раньше",
                    removed, DAYS_AFTER_FINISH);
        }
        saves.purgeFinishedReplays(cutoffTurn);
        replays.purgeImported(Instant.now().minus(java.time.Duration.ofDays(DAYS_AFTER_FINISH)));
    }
}
