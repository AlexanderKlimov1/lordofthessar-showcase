package com.sddnw.server.service;

/**
 * Числа соцблока входной сцены (22.12.2026, требование хозяина проекта) — одним
 * местом, как всякое правило игры.
 * <p>
 * «Онлайн — человек, открывший страницу и совершивший действия не более чем 3 минуты
 * назад» — прямое слово хозяина. Пульсом служат запросы соцблока: пока меню открыто,
 * клиент спрашивает состояние раз в несколько секунд, и этого довольно, чтобы
 * держаться в окне; закрытая страница перестаёт спрашивать, и через три минуты
 * игрок честно уходит в офлайн.
 */
public final class SocialRules {

    private SocialRules() {
    }

    /** Сколько минут назад было последнее действие ещё-online-игрока. */
    public static final int ONLINE_MINUTES = 3;

    /** Сколько строк списка отдавать: онлайн-народ и друзья; большие числа экрану не нужны. */
    public static final int LIST_LIMIT = 200;

    /** Сколько символов в сообщении чата: реплика, а не простыня. */
    public static final int MESSAGE_MAX = 300;

    /** Сколько секунд обязано пройти между сообщениями одного автора: защита от потока. */
    public static final int MESSAGE_INTERVAL_SECONDS = 2;

    /** Сколько сообщений ленты отдаётся новоприбывшему: последний экран разговоров. */
    public static final int HISTORY_MESSAGES = 50;

    /**
     * Сколько реплик личной переписки отдаётся новоприбывшему (22.12.2026): разговор
     * двоих читается с конца, как общий чат.
     */
    public static final int DM_HISTORY = 200;

    /** Сколько дней живёт личная переписка (требование хозяина: «история за 1 год»). */
    public static final int DM_DAYS = 365;

    /** Пульс живого меню: столько секунд между запросами состояния у клиента. */
    public static final int POLL_SECONDS = 5;

    /** Онлайн ли: последнее действие в пределах окна. */
    public static boolean online(java.time.OffsetDateTime lastAction, java.time.OffsetDateTime now) {
        return lastAction != null && lastAction.plusMinutes(ONLINE_MINUTES).isAfter(now);
    }
}
