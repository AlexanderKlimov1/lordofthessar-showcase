package com.sddnw.server.service;

import java.time.OffsetDateTime;

/**
 * Сроки лобби — 20.12.2026, решение хозяина проекта (жалоба игрока: партию можно было начать,
 * пока второй выбирает расу, и тот в игру уже не попадал).
 * <p>
 * Вошедший выбирает расу, знамя и имена УЖЕ В ЛОББИ, и, закончив, помечается готовым
 * ({@code PlayerEntity.lobbyReady}). Старт требует готовности всех. Не готовому
 * даётся {@link #READY_SECONDS} с входа; по их истечении сервер спрашивает «нужно ли ещё
 * время» и ждёт ответа {@link #CONFIRM_SECONDS}; молчание помечает игрока AFK — создатель
 * вправе удалить молчащего из лобби. Ответ «нужно» продлевает выбор до {@link #EXTEND_SECONDS},
 * и по их истечении вопрос звучит снова.
 * <p>
 * Чистое правило без базы: держат юнит-тесты, а часы лобби ({@code TurnClock} →
 * {@code GameService.lobbyTick}) зовут его каждую пару секунд.
 */
public final class LobbyReadyRules {

    /** Сколько секунд неготовому даётся на выбор до первого вопроса сервера. */
    public static final int READY_SECONDS = 180;

    /** Сколько секунд даётся на ответ «нужно ли ещё время». */
    public static final int CONFIRM_SECONDS = 15;

    /** Сколько секунд продлевает ответ «нужно ещё время». */
    public static final int EXTEND_SECONDS = 120;

    private LobbyReadyRules() {
    }

    /** Миг, когда выбор неготового игрока считается затянувшимся и пора спросить его. */
    public static OffsetDateTime askAt(OffsetDateTime joinedAt, OffsetDateTime graceUntil) {
        OffsetDateTime base = graceUntil != null ? graceUntil : joinedAt;
        return base != null ? base.plusSeconds(READY_SECONDS) : null;
    }

    /** Пора ли спросить неготового игрока, нужно ли ему ещё время. */
    public static boolean shouldAsk(OffsetDateTime joinedAt, OffsetDateTime graceUntil,
                                    OffsetDateTime confirmAt, OffsetDateTime now) {
        if (confirmAt != null) {
            return false; // уже спросили — ждём ответ или пометку AFK
        }
        OffsetDateTime askAt = askAt(joinedAt, graceUntil);
        return askAt != null && now.isAfter(askAt);
    }

    /** Истёк ли срок ответа на вопрос «нужно ли ещё время». */
    public static boolean confirmExpired(OffsetDateTime confirmAt, OffsetDateTime now) {
        return confirmAt != null && now.isAfter(confirmAt.plusSeconds(CONFIRM_SECONDS));
    }

    /** До какого мига ответ «нужно ещё время» продлевает выбор. */
    public static OffsetDateTime extendedUntil(OffsetDateTime now) {
        return now.plusSeconds(EXTEND_SECONDS);
    }
}
