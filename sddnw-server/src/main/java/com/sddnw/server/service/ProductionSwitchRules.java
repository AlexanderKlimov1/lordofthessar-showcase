package com.sddnw.server.service;

import com.sddnw.server.domain.ColonyProject;

/**
 * Сколько запаса колонии переходит в новую стройку — 22.10.2026, решение хозяина проекта.
 * <p>
 * Вложенное производство лежит на колонии ({@code PlanetEntity.projectPoints}) и при смене
 * стройки переходит в новую, но не целиком — это отступление от MOO II, где оно переходило без
 * потерь, и оно и есть цена «Накопления» ({@link ColonyProject#STORAGE}):
 * <ul>
 *   <li>смена стройки — теряется {@code 100 − KEEP_PERCENT} = 80%;</li>
 *   <li>уход из накопления — теряется {@code 100 − STORAGE_KEEP_PERCENT} = 70%, а технология
 *       Improved Storage (действие {@code STORAGE_KEEP_PERCENT}) сокращает потерю до 50%;</li>
 *   <li>шпион из накопления — только при казармах морской пехоты, иначе теряется всё;</li>
 *   <li>дома и товары — НЕ УЧАСТВУЮТ (20.12.2026): смена на них и с них запаса не режет.</li>
 * </ul>
 * Штраф берётся только за СМЕНУ стройки (игроком или порядком стройки) и за уход из накопления;
 * остаток после достройки уходит в следующее из очереди без потерь — смены тут нет. И только РАЗ ЗА ХОД,
 * да и тот — В КОНЦЕ хода, а не в момент клика (19.12.2026, жалоба игрока; прежде — 23.10.2026 — запас
 * резала первая смена на месте, и вернувшийся прежнюю стройку тем же ходом всё равно терял 80%):
 * первая смена хода помнит, с чего ушли ({@code PlanetEntity.projectSwitchFrom},
 * {@code ColonyService.setProject}), а фаза производства в конце хода снимает отметку, режет запас —
 * и только если стройка к концу хода действительно другая: вернувшие прежнюю не платят ничего,
 * сколько бы раз ни передумали в пределах хода.
 * <p>
 * Чистое правило: немедленное списание ({@code ColonyService.applySwitch}) зовут уход из накопления
 * очередью или автостроем и ИИ — их смена и есть конец хода; отложенное ({@code ColonyService.resolveSwitch})
 * — фаза производства за смены руками. Держат правило юнит-тесты, а клиент показывает ту же долю
 * в предупреждении перед сменой.
 */
public final class ProductionSwitchRules {

    /** Сколько процентов запаса остаётся при смене стройки. */
    public static final int KEEP_PERCENT = 20;

    /** Сколько процентов запаса остаётся при уходе из накопления — без технологии. */
    public static final int STORAGE_KEEP_PERCENT = 30;

    /**
     * Потолок суммарной доли накопления — 27.12.2026, решение хозяина проекта: лестница
     * технологий (Improved Storage +20, Military Storage +10, Improved Marketplaces +20,
     * Ultimate Storage Logistics +50, Galactic Logistics +100) набирает 230% от базовых 30,
     * и без потолка она уходила бы в бесконечную бесплатную прибавку. За 100% доля всё равно
     * «бесплатная»: смена из накопления ничего не теряет, и излишек запаса уходит в следующую
     * постройку очереди целиком — копить впрок больше не нужно, и «Накопление» исчезает из
     * списка стройки ({@code ColonyService.buildable}).
     */
    public static final int STORAGE_KEEP_CAP_PERCENT = 200;

    /** Казармы, без которых шпиона из накопления не подготовить. */
    public static final String BARRACKS = "marine-barracks";

    private ProductionSwitchRules() {
    }

    /**
     * Доля запаса, которая перейдёт в стройку {@code to}, если сменить на неё {@code from}, в процентах.
     * <p>
     * ДОМА И ТОВАРЫ В МЕХАНИКЕ ЗАПАСА НЕ УЧАСТВУЮТ (20.12.2026, решение хозяина проекта): они расходуют
     * производство хода, а не накопленное, и смена на них и с них запаса не режет — переключившийся
     * на дома «на минутку» не теряет ходов сбережений. Накопление — участник, и уход из него
     * по-прежнему стоит запаса; «обойти» плату через дом не выйдет в пределах одного хода — штраф
     * конца хода считается от стройки начала хода до итоговой.
     * <p>
     * Доля накопления складывается из базовых 30% и технологий и с 27.12.2026 может ПЕРЕВАЛИТЬ
     * за 100 — до {@link #STORAGE_KEEP_CAP_PERCENT}: излишек запаса при уходе становится
     * прибавкой, «избыток накопленной продукции переносится на следующую постройку из очереди».
     *
     * @param storageBonus прибавка к доле из накопления от технологий (Improved Storage — 20)
     * @param barracks     в колонии стоят казармы морской пехоты
     */
    public static int keepPercent(String from, String to, int storageBonus, boolean barracks) {
        if (from == null || from.equals(to)) {
            return 100;
        }
        if (ColonyProject.HOUSING.equals(from) || ColonyProject.TRADE_GOODS.equals(from)
                || ColonyProject.HOUSING.equals(to) || ColonyProject.TRADE_GOODS.equals(to)) {
            return 100;
        }
        if (ColonyProject.STORAGE.equals(from)) {
            if (ColonyProject.SPY.equals(to) && !barracks) {
                return 0;
            }
            return Math.min(STORAGE_KEEP_CAP_PERCENT, STORAGE_KEEP_PERCENT + Math.max(0, storageBonus));
        }
        return KEEP_PERCENT;
    }

    /**
     * Довольна ли империя долей накопления — 27.12.2026: за 100% «Накопление» из списка
     * стройки исчезает, смена из него ничего не теряет, и копить впрок больше не нужно.
     */
    public static boolean storageSatisfied(int storageBonus) {
        return STORAGE_KEEP_PERCENT + Math.max(0, storageBonus) >= 100;
    }

    /** Сколько единиц запаса перейдёт в новую стройку. */
    public static int kept(int stock, String from, String to, int storageBonus, boolean barracks) {
        return Math.max(0, stock) * keepPercent(from, to, storageBonus, barracks) / 100;
    }
}
