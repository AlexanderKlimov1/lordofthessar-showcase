package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.repository.history.ChatMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Фоновые дела соцблока (22.12.2026): чистка чата старше суток. Запись пульсов в базу
 * ({@link #writeSeen}) тоже здесь — транзакционным методом чужого бина, которого зовёт
 * тик соцблока: {@code @Scheduled} и {@code @Transactional} живут каждый за своим
 * прокси Spring (грабли из правила проекта — соседний метод своего бина транзакцию не передаёт).
 */
@Service
public class SocialSeenStore {

    private static final Logger log = LoggerFactory.getLogger(SocialSeenStore.class);

    /** Сколько живёт реплика чата: разговор, а не архив. */
    public static final int CHAT_DAYS = 1;

    /** Сколько живёт личная переписка (22.12.2026, требование хозяина: «история за 1 год»). */
    public static final int DM_DAYS = com.sddnw.server.service.SocialRules.DM_DAYS;

    private final AccountRepository accounts;
    private final ChatMessageRepository messages;
    private final com.sddnw.server.repository.history.DirectMessageRepository directs;

    public SocialSeenStore(AccountRepository accounts, ChatMessageRepository messages,
                           com.sddnw.server.repository.history.DirectMessageRepository directs) {
        this.accounts = accounts;
        this.messages = messages;
        this.directs = directs;
    }

    /**
     * Записать снятые пульсы: последним онлайном считается САМЫЙ ПОЗДНИЙ из живого пульса и
     * того, что уже стоит, — тик не должен откатывать свежее. Зовётся тиком
     * {@link SocialService} — транзакционный метод чужого бина, как требует грабля из
     * правила проекта.
     */
    @Transactional(value = "historyTransactionManager")
    public void writeSeen(Map<UUID, OffsetDateTime> snapshot) {
        List<AccountEntity> rows = accounts.findAllById(snapshot.keySet());
        for (AccountEntity row : rows) {
            OffsetDateTime live = snapshot.get(row.getId());
            if (row.getLastSeen() == null || live.isAfter(row.getLastSeen())) {
                row.setLastSeen(live);
            }
        }
        accounts.saveAll(rows);
    }

    @Scheduled(initialDelay = 300_000, fixedDelay = 3_600_000)
    public void purgeChat() {
        int removed = purgeMessages(OffsetDateTime.now().minusDays(CHAT_DAYS));
        if (removed > 0) {
            log.info("Убрано реплик чата: {} — старше {} дн.", removed, CHAT_DAYS);
        }
        // Личная переписка живёт год — тем же разом, что и чат: база не копится,
        // а вернувшийся видит разговор месяца давности.
        int goneDirect = purgeDirect(OffsetDateTime.now().minusDays(DM_DAYS));
        if (goneDirect > 0) {
            log.info("Убрано реплик личной переписки: {} — старше {} дн.", goneDirect, DM_DAYS);
        }
    }

    /** Чистка одним модифицирующим запросом: ради лога считается отдельным счётом. */
    @Transactional(value = "historyTransactionManager")
    public int purgeMessages(OffsetDateTime before) {
        long doomed = messages.countByCreatedAtBefore(before);
        if (doomed > 0) {
            messages.deleteByCreatedAtBefore(before);
        }
        return (int) doomed;
    }

    /** Годовая чистка лички — тем же способом. */
    @Transactional(value = "historyTransactionManager")
    public int purgeDirect(OffsetDateTime before) {
        long doomed = directs.countByCreatedAtBefore(before);
        if (doomed > 0) {
            directs.deleteByCreatedAtBefore(before);
        }
        return (int) doomed;
    }
}
