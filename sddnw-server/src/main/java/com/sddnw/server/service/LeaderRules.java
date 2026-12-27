package com.sddnw.server.service;

import com.sddnw.server.domain.Leader;
import org.springframework.stereotype.Service;

/**
 * Числовые правила лидеров — п. 6. Правятся только здесь.
 * <p>
 * <b>Что взято у оригинала дословно</b> (StrategyWiki, Hiring Leaders): по четыре места
 * на каждый род лидеров; нанятый лидер получает
 * очко опыта за ход, даже сидя без назначения; отказанный уходит к другим, поднявшись на
 * звание; лидеры появляются примерно в порядке званий — магистратов раньше сотого хода не
 * ждут; способность «Знаменитость» удешевляет наём и жалованье остальных, и из нескольких
 * знаменитостей считается только сильнейшая; «Богач» жалованья не берёт, а приносит
 * десять кредитов за ход.
 * <p>
 * <b>Что реконструировано:</b> сама цена найма и жалованье. Оригинал их не публикует —
 * известно только, что наём стоит «обычно немало», а жалованье идёт за ход. Опора для
 * реконструкции есть в самом справочнике: скидка «Знаменитости» задана в кредитах
 * (−60, −90, −120, −180, −270), и цена обязана быть такой, чтобы эта скидка была заметной,
 * но не решающей. Отсюда цена в сотнях кредитов, растущая со званием и числом
 * способностей, и жалованье в двадцатую её часть.
 * <p>
 * <b>Раса решает, кто и как часто приходит</b> (п. 7). В MOO II это две зеркальные
 * особенности: у отталкивающей расы выбор лидеров беднее, дороже и реже, у обаятельной —
 * наоборот. Здесь это ровно то же: вероятность появления умножается, цена делится, а у
 * отталкивающей расы вдобавок не появляются лидеры с дипломатическими способностями —
 * им у неё нечего делать.
 */
@Service
public class LeaderRules {

    /** Мест под лидеров каждого рода — как в оригинале, по четыре. */
    public static final int SLOTS_PER_KIND = 4;

    /**
     * Сколько ходов предложение ждёт решения игрока — тридцать, как в оригинале. С 07.12.2026 (решение хозяина
     * проекта) срок отсчитывается от появления и не зависит от ответа игрока: отказ больше не прогоняет лидера,
     * так что предложение живёт свой срок целиком, и брать его — из оригинала.
     */
    public static final int OFFER_LIFETIME_TURNS = 30;

    /**
     * ПРЕДЛАГАЮТ ПО КАРМАНУ — отступление от оригинала (решение хозяина проекта 23.10.2026): на сотом ходу лидер
     * за 1000 gc при доходе 15–20 gc в ход — не предложение, а насмешка, его не нанять, пока он ждёт. Приходит
     * только тот, на кого казна плюс доход за столько ходов («за 15–20 ходов максимум») уже наберётся.
     */
    public static final int AFFORD_TURNS = 20;

    /** Очков опыта за ход службы: нанятый растёт, даже сидя в резерве. */
    public static final int EXPERIENCE_PER_TURN = 1;

    /**
     * Сколько ходов лидер добирается до назначения. В оригинале пять, а мгновенно — только
     * туда, где стоит офицерский резерв (родная система).
     */
    public static final int TRAVEL_TURNS = 5;

    /** Вероятность появления нового лидера в ход, процентов. */
    private static final int OFFER_CHANCE_PERCENT = 6;

    /** Во сколько раз реже приходят лидеры к отталкивающей расе и чаще — к обаятельной. */
    private static final double REPULSIVE_OFFER = 0.5;
    private static final double CHARISMATIC_OFFER = 1.5;

    /** Во столько же раз дороже и дешевле обходится наём. */
    private static final double REPULSIVE_COST = 1.5;
    private static final double CHARISMATIC_COST = 0.5;

    /**
     * ЦЕНА НАЙМА — как в оригинале (25.10.2026, сверка хозяина проекта: «лидеры стоят слишком дорого»). MOO II, патч
     * 1.50, руководство («Leaders Skill Cost») и {@code skill_cost} config.json: цена способности — её число × 10 gc за
     * каждое звание («assassin… 20 BC for a Level 1 leader… 40 BC for a L2»), выдающаяся способность ({@code skill2})
     * — вдвое; «Богач» удваивает цену всех способностей лидера; технология в приданое — 10 / 30 / 40 gc по цене в
     * очках (меньше 1000, меньше 5000, больше), тоже за каждое звание. Прежняя реконструкция (150 за звание, 50 за
     * способность, 150 за технологию) делала лидера первого звания впятеро дороже оригинала.
     */
    private static final java.util.Map<String, Integer> SKILL_COST = java.util.Map.ofEntries(
            java.util.Map.entry("ASSASSIN", 2), java.util.Map.entry("DIPLOMAT", 1),
            java.util.Map.entry("ENGINEER", 3), java.util.Map.entry("ENVIRONMENTALIST", 2),
            java.util.Map.entry("FAMOUS", 2), java.util.Map.entry("FARMING", 3),
            java.util.Map.entry("FIGHTER_PILOT", 3), java.util.Map.entry("FINANCIAL", 3),
            java.util.Map.entry("GALACTIC_LORE", 2), java.util.Map.entry("HELMSMAN", 4),
            java.util.Map.entry("INSTRUCTOR", 1), java.util.Map.entry("LABOR", 3),
            java.util.Map.entry("MEDICINE", 2), java.util.Map.entry("MEGAWEALTH", 1),
            java.util.Map.entry("NAVIGATOR", 1), java.util.Map.entry("OPERATIONS", 2),
            java.util.Map.entry("ORDNANCE", 3), java.util.Map.entry("RESEARCHER", 2),
            java.util.Map.entry("SCIENCE", 3), java.util.Map.entry("SECURITY", 1),
            java.util.Map.entry("SPIRITUAL", 4), java.util.Map.entry("SPY_MASTER", 3),
            java.util.Map.entry("TACTICS", 2), java.util.Map.entry("TELEPATH", 2),
            java.util.Map.entry("TRADER", 2), java.util.Map.entry("WEAPONRY", 3));

    /** Командос стоит по-разному у колониального и корабельного лидера ({@code skill_cost_commando}: 1 и 3). */
    private static final int COMMANDO_COLONY_COST = 1;
    private static final int COMMANDO_SHIP_COST = 3;

    /**
     * Прирост способности за уровень у ОБЫЧНОЙ её степени — по справочнику лидеров (StrategyWiki): выдающаяся растёт в
     * полтора раза быстрее (рабочий 10 и 15, оружейник 5 и 7,5), по этому и отличается — отдельного признака в
     * справочнике нет.
     */
    private static final java.util.Map<String, Double> NORMAL_PER_LEVEL = java.util.Map.ofEntries(
            java.util.Map.entry("ASSASSIN", 2.0), java.util.Map.entry("COMMANDO", 2.0),
            java.util.Map.entry("DIPLOMAT", 10.0), java.util.Map.entry("ENGINEER", 2.0),
            java.util.Map.entry("ENVIRONMENTALIST", 10.0), java.util.Map.entry("FAMOUS", 60.0),
            java.util.Map.entry("FARMING", 10.0), java.util.Map.entry("FIGHTER_PILOT", 5.0),
            java.util.Map.entry("FINANCIAL", 10.0), java.util.Map.entry("GALACTIC_LORE", 7.5),
            java.util.Map.entry("HELMSMAN", 5.0), java.util.Map.entry("INSTRUCTOR", 1.0),
            java.util.Map.entry("LABOR", 10.0), java.util.Map.entry("MEDICINE", 10.0),
            java.util.Map.entry("MEGAWEALTH", 0.0), java.util.Map.entry("NAVIGATOR", 0.5),
            java.util.Map.entry("OPERATIONS", 2.0), java.util.Map.entry("ORDNANCE", 5.0),
            java.util.Map.entry("RESEARCHER", 5.0), java.util.Map.entry("SCIENCE", 10.0),
            java.util.Map.entry("SECURITY", 2.0), java.util.Map.entry("SPIRITUAL", 5.0),
            java.util.Map.entry("SPY_MASTER", 2.0), java.util.Map.entry("TACTICS", 6.0),
            java.util.Map.entry("TELEPATH", 2.0), java.util.Map.entry("TRADER", 10.0),
            java.util.Map.entry("WEAPONRY", 5.0));

    /** Число способности у лидера со случайным набором — средняя цена способности оригинала. */
    private static final int RANDOM_SKILL_COST = 2;

    /** Ниже этой цены наём не опускается и со скидкой «Знаменитости»: даром не служит никто. */
    private static final int MIN_HIRE_COST = 10;

    /** Жалованье — двадцатая часть цены найма за ход. */
    private static final int SALARY_DIVISOR = 20;

    /** Сколько кредитов за ход приносит «Богач» — число оригинала. */
    public static final int MEGAWEALTH_CREDITS = 10;

    /**
     * Наберёт ли игрок на наём, пока лидер ждёт: казна плюс доход за {@link #AFFORD_TURNS} ходов. Долг и убыток
     * считаются нулём — у разорённой империи предложений нет, пока она не встанет на ноги.
     *
     * @param income чистый доход за ход: колонии минус жалованье уже нанятых
     */
    public Boolean affordable(Integer cost, Integer credits, Integer income) {
        return cost <= Math.max(0, credits) + Math.max(0, income) * AFFORD_TURNS;
    }

    /**
     * Вероятность, что в этот ход появится новый лидер, — в процентах.
     * <p>
     * Раса меняет частоту, как в оригинале: отталкивающей реже, обаятельной чаще.
     */
    public Integer offerChancePercent(Boolean repulsive, Boolean charismatic) {
        double chance = OFFER_CHANCE_PERCENT;
        if (Boolean.TRUE.equals(repulsive)) {
            chance *= REPULSIVE_OFFER;
        }
        if (Boolean.TRUE.equals(charismatic)) {
            chance *= CHARISMATIC_OFFER;
        }
        return (int) Math.round(chance);
    }

    /**
     * Цена найма — реконструкция, см. описание класса.
     *
     * @param rankIndex номер звания лидера с нуля
     * @param famousDiscount скидка сильнейшей «Знаменитости» на службе, кредитов
     */
    public Integer hireCost(Leader leader, Integer rankIndex, Integer famousDiscount,
                            Boolean repulsive, Boolean charismatic) {
        return hireCost(leader, rankIndex, famousDiscount, repulsive, charismatic, java.util.List.of());
    }

    /**
     * Цена найма по правилу оригинала (см. {@link #SKILL_COST}).
     *
     * @param techLevelCosts цена в очках исследований каждой технологии, которую лидер приносит
     */
    public Integer hireCost(Leader leader, Integer rankIndex, Integer famousDiscount,
                            Boolean repulsive, Boolean charismatic, java.util.List<Integer> techLevelCosts) {
        int level = rankIndex + 1;
        int skills = 0;
        if (leader.skills().isEmpty()) {
            skills = RANDOM_SKILL_COST * Math.max(0, leader.randomSkills() == null ? 0 : leader.randomSkills());
        }
        for (Leader.LeaderSkill skill : leader.skills()) {
            int base = "COMMANDO".equals(skill.ability())
                    ? (leader.kind() == com.sddnw.server.domain.enums.LeaderKind.SHIP ? COMMANDO_SHIP_COST
                            : COMMANDO_COLONY_COST)
                    : SKILL_COST.getOrDefault(skill.ability(), RANDOM_SKILL_COST);
            double normal = NORMAL_PER_LEVEL.getOrDefault(skill.ability(), 0.0);
            boolean superior = Math.abs(skill.perLevel() == null ? 0 : skill.perLevel()) > Math.abs(normal) + 1e-9;
            skills += superior ? 2 * base : base;
        }
        if (Boolean.TRUE.equals(leader.has("MEGAWEALTH"))) {
            skills *= 2;
        }
        int techs = 0;
        for (Integer points : techLevelCosts) {
            techs += points == null || points < 1000 ? 1 : points < 5000 ? 3 : 4;
        }
        // Технологий, о цене которых не сказали, — по самой дешёвой ступени.
        techs += Math.max(0, leader.techs().size() - techLevelCosts.size());
        double cost = 10.0 * level * (skills + techs);
        if (Boolean.TRUE.equals(repulsive)) {
            cost *= REPULSIVE_COST;
        }
        if (Boolean.TRUE.equals(charismatic)) {
            cost *= CHARISMATIC_COST;
        }
        // Скидка знаменитости вычитается последней и не уводит цену ниже MIN_HIRE_COST: даром
        // лидеры не служат даже у самой прославленной империи.
        return Math.max(MIN_HIRE_COST, (int) Math.round(cost) - famousDiscount);
    }

    /**
     * Жалованье за ход. «Богач» его не берёт вовсе — вместо этого приносит казне
     * {@link #MEGAWEALTH_CREDITS}, и это считается отдельно, при подсчёте дохода.
     */
    public Integer salary(Leader leader, Integer hireCost) {
        if (Boolean.TRUE.equals(leader.has("MEGAWEALTH"))) {
            return 0;
        }
        return Math.max(1, hireCost / SALARY_DIVISOR);
    }

    /**
     * Сила способности при этом звании: базовое значение плюс прирост за каждое звание
     * сверх стартового. Дробный прирост оригинала («+7 или 8 за уровень») округляется
     * к ближайшему целому — половинки в описании и означают чередование.
     */
    public Integer skillValue(Leader.LeaderSkill skill, Integer rankIndex, Integer startRankIndex) {
        int levels = Math.max(0, rankIndex - startRankIndex);
        return (int) Math.round(skill.value() + skill.perLevel() * levels);
    }

    /**
     * Годится ли лидер этой империи. Отталкивающей расе не предлагают дипломатов и
     * торговцев: договоров она не ведёт, и такой лидер был бы обманом — деньги за
     * способность, которая ничего не делает.
     */
    public Boolean suitable(Leader leader, Boolean repulsive) {
        if (!Boolean.TRUE.equals(repulsive)) {
            return Boolean.TRUE;
        }
        return !Boolean.TRUE.equals(leader.has("DIPLOMAT"))
                && !Boolean.TRUE.equals(leader.has("TRADER"));
    }

    /**
     * Не рано ли этому лидеру появляться — п. 6.
     * <p>
     * В оригинале лидеры приходят примерно в порядке званий: администраторы сразу,
     * магистратов раньше сотого хода не ждут, комиссаров — раньше сто пятидесятого.
     * Здесь это тот же порядок: ход должен быть не меньше стартового опыта, делённого на
     * два, — так пороги и складываются в 0, 30, 75, 150 и 250 ходов.
     */
    public Boolean dueByTurn(Leader leader, Integer turn) {
        return turn >= leader.startExperience() / 2;
    }
}
