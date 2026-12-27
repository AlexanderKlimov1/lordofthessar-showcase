package com.sddnw.server.domain.enums;

import java.util.Set;

/**
 * Ступень доступа учётной записи — ролевая модель (25.10.2026, решение хозяина проекта; backlog-promo, пункты 40
 * и 42).
 * <p>
 * Ступень — не роль ({@link AccountRole}): роль говорит, кто запись для сервера (гость, игрок, модератор,
 * администратор), а ступень — что ей открыто в игре. Ступень выводится из действующих прав записи
 * ({@code account_entitlement}): право истекает и отзывается, роль — нет, а ступени назначаются руками и позже —
 * покупкой (пункт 43). Права одного вида с именем ступени и есть ступень; у записи без такого права — «Новичок».
 * Порядок перечисления — от старшей к младшей: у записи с несколькими правами действует старшая.
 */
public enum AccessTier {

    /**
     * Отец-основатель — без ограничений в игре и со всей админкой, КРОМЕ удаления (решение хозяина проекта,
     * 25.10.2026; backlog-promo, пункт 64): {@code AccountService.administers}, удаление —
     * {@code requireOwner}. Назначается только руками.
     */
    FOUNDER(null, true, true),

    /**
     * Сооснователь — ранний доступ за 100 $ (+ налог): всё, что есть в игре, кроме администрирования, и бонусы
     * участия — голоса за опции и приоритеты, предложения механик, анализ расы взломщиком раз в квартал, знак
     * основателя (backlog-promo, пункт 65). Мест — сто.
     */
    CO_FOUNDER(100, true, true),

    /** Альфа-тестер — всё, что есть в игре, кроме администрирования, бесплатно. Мест — десять. */
    ALPHA_TESTER(10, true, true),

    /** Игрок — играет без ограничений: 25 $ (+ налог). */
    PLAYER(null, true, false),

    /**
     * Новичок — зарегистрированная запись без купленной ступени: играет бесплатно на малой и средней галактике, но
     * своих проектов кораблей и порядков стройки в библиотеку не сохраняет.
     */
    NOVICE(null, false, false),

    /** Гость — без регистрации; его границу держит {@code GuestGameRules}. */
    GUEST(null, false, false);

    /** Галактики, открытые новичку. */
    public static final Set<GalaxySize> NOVICE_GALAXIES = Set.of(GalaxySize.SMALL, GalaxySize.MEDIUM);

    /** Мест на ступени; пусто — без счёта. */
    private final Integer seats;

    /** Игра без ограничений: любые галактики, библиотека проектов и порядков стройки. */
    private final Boolean fullGame;

    /**
     * Всё, что есть в игре, кроме администрирования: сверх игры — страницы прибора (баланс рас, «как сделано») и
     * свои наборы справочников. Прежде это давал пакет основателя (право FOUNDER, ныне CO_FOUNDER).
     */
    private final Boolean everything;

    AccessTier(Integer seats, Boolean fullGame, Boolean everything) {
        this.seats = seats;
        this.fullGame = fullGame;
        this.everything = everything;
    }

    public Integer seats() {
        return seats;
    }

    public Boolean fullGame() {
        return fullGame;
    }

    public Boolean everything() {
        return everything;
    }

    /** Назначается ли ступень правом (руками или покупкой): новичок и гость — нет, это отсутствие права. */
    public Boolean granted() {
        return this != NOVICE && this != GUEST;
    }

    /** Открыта ли ступени эта галактика: пустой размер — размер по умолчанию, как у создания партии. */
    public Boolean allows(GalaxySize size) {
        return fullGame || NOVICE_GALAXIES.contains(size == null ? GalaxySize.DEFAULT : size);
    }

    /** Ключ названия в словаре сервера. */
    public String labelKey() {
        return "account.tier." + name();
    }

    /**
     * Ступень записи по роли и действующим правам. Администратор — отец-основатель: хозяин сервера ограничений не
     * знает. Модератору без купленной ступени — игрок: служба не должна упираться в стену новичка.
     */
    public static AccessTier of(AccountRole role, java.util.Collection<String> activeKinds) {
        if (role == AccountRole.GUEST) {
            return GUEST;
        }
        if (role == AccountRole.ADMIN) {
            return FOUNDER;
        }
        for (AccessTier tier : values()) {
            if (tier.granted() && activeKinds.contains(tier.name())) {
                return tier;
            }
        }
        return role == AccountRole.MODERATOR ? PLAYER : NOVICE;
    }
}
