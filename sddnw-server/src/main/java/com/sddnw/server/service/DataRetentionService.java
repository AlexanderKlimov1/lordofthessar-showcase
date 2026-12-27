package com.sddnw.server.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Сроки хранения данных игроков — политика конфиденциальности (policy.html, «Данные игроков»).
 * <p>
 * Раз в сутки, ночью по Москве — рядом с ночной резервной копией, когда играют меньше всего.
 * Сама уборка и сроки — в {@link AccountService#purgeStale()}: что принадлежит записи, знает
 * только она, и второго списка «что удалить» заводить нельзя — разъедется с удалением записи
 * по просьбе игрока.
 * <p>
 * Отдельный бин, а не метод самой службы записей: {@code @Transactional} работает только через
 * прокси Spring, а вызов из своего же бина его минует (грабли из правила проекта).
 */
@Service
public class DataRetentionService {

    private static final Logger log = LoggerFactory.getLogger(DataRetentionService.class);

    private final AccountService accounts;

    public DataRetentionService(AccountService accounts) {
        this.accounts = accounts;
    }

    /**
     * 01:50 UTC = 04:50 МСК — сразу после ночной копии (01:30 UTC), чтобы та ещё помнила убранное.
     * Расписание настраивается ({@code sddnw.retention.cron}) ради проверки: иначе уборку не увидеть
     * раньше ночи.
     */
    @Scheduled(cron = "${sddnw.retention.cron:0 50 1 * * *}", zone = "UTC")
    public void purge() {
        int[] removed = accounts.purgeStale();
        log.info("Уборка по срокам хранения: гостей {}, неподтверждённых регистраций {}, шагов воронки без записи {}, "
                + "просроченных пропусков {}, строк браузеров {}", removed[0], removed[1], removed[2], removed[3], removed[4]);
    }
}
