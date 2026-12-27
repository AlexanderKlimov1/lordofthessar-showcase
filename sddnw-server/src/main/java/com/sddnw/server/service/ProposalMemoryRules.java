package com.sddnw.server.service;

/**
 * Память ИИ о прошлом предложении человеку — п. 15 (решение хозяина проекта 22.10.2026): «ИИ должен запоминать
 * предыдущий ответ, и если отношения не изменились, не повторять предложение чаще, чем раз в 25 ходов».
 * <p>
 * Прежде ничто не помнило отказа: строка предложения удалялась после ответа, и посол с тем же обменом
 * технологиями приходил каждый ход. Теперь у отношения «ИИ → человек» записан последний вопрос каждого рода
 * (договор, обмен): ход, доверие ИИ к человеку в тот миг и ответ. Отношения «изменились», если доверие с тех
 * пор сдвинулось не меньше чем на {@link #TRUST_CHANGE}.
 */
public final class ProposalMemoryRules {

    /** После отказа при прежних отношениях — не раньше, чем через столько ходов. */
    public static final int AFTER_REFUSAL = 25;

    /** После согласия или при изменившихся отношениях — не раньше, чем через столько ходов: посол не ходит каждый ход. */
    public static final int MIN_GAP = 10;

    /** На сколько должно сдвинуться доверие, чтобы отношения считались изменившимися. */
    public static final int TRUST_CHANGE = 10;

    /** Сколько ходов знакомства, прежде чем ИИ предложит человеку договор: сперва узнать, потом связывать себя. */
    public static final int ACQUAINTANCE_BEFORE_TREATY = 10;

    private ProposalMemoryRules() {
    }

    /**
     * Можно ли снова спросить — по памяти о прошлом вопросе того же рода.
     *
     * @param askedTurn ход прошлого вопроса; пусто — не спрашивали
     * @param askedTrust доверие ИИ к человеку в тот миг
     * @param accepted ответ: да, нет; пусто — ответа ещё нет (вопрос висит или снят без ответа и считается отказом)
     */
    public static boolean mayAsk(Integer askedTurn, Integer askedTrust, Boolean accepted, int turn, int trustNow) {
        if (askedTurn == null) {
            return true;
        }
        int gap = turn - askedTurn;
        if (Boolean.TRUE.equals(accepted)) {
            return gap >= MIN_GAP;
        }
        boolean changed = askedTrust == null || Math.abs(trustNow - askedTrust) >= TRUST_CHANGE;
        return gap >= AFTER_REFUSAL || (changed && gap >= MIN_GAP);
    }
}
