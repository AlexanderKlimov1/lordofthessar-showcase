package com.sddnw.server.service;

import com.sddnw.server.domain.ShipHull;
import com.sddnw.server.domain.ShipStats;
import com.sddnw.server.domain.enums.SpaceMonster;
import com.sddnw.server.domain.RaceEffects;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Из чего чудище собрано для тактического боя — п. 8, п. 11.1.
 * <p>
 * <b>Состав — оригинала</b> (22.10.2026): лист monsters таблиц патча 1.50 ({@code MANUAL_150.xls}) и
 * значения по умолчанию его {@code config.json} — прочность тела, боевая скорость, компьютер (BA),
 * защита (BD), стволы с модификациями и особые системы. Лежит он данными: у тела в
 * {@code ship-components.json} — поле {@code loadout}, части — компоненты с признаком {@code monster}.
 * Прежде у всех чудищ были одни «когти» числом по силе — реконструкция тех времён, когда таблиц
 * оригинала у проекта не было.
 * <p>
 * <b>Сила следует из состава, а не наоборот.</b> Быстрый бой ИИ сравнивает силу ({@link
 * SpaceMonster#getStrength()}, та же мера, что у флота), тактическое поле — корабль. Чтобы игра не
 * отвечала на один вопрос двумя числами, сила чудища — это {@code ShipDesignRules.power} его
 * состава ({@link #fullStrength}); число в {@code SpaceMonster} обязано с ней совпадать (держит
 * {@code MonsterBattleRulesTest}).
 * <p>
 * <b>Рана видна в теле, а не в ударе.</b> Ослабевшее чудище ({@code star_system.monster_strength}
 * ниже полной силы) выходит на поле с теми же стволами, но с той долей прочности и брони, какая у
 * него осталась ({@link #woundedBody}): у сторожа оригинала одно тело и один набор голов, и раненая
 * гидра дышит всеми тремя. Обратный перевод — после боя силой становится доля уцелевшего тела
 * ({@link #leftAfter}).
 */
@Component
public class MonsterBattleRules {

    /** Прежнее тело чудища: когти — только ради проектов боёв, сыгранных до 22.10.2026. */
    public static final String CLAWS = "monster-claws";

    /** Прежнее тело чудища: шкура — см. {@link #CLAWS}. */
    public static final String HIDE = "monster-hide";

    /** Прежнее тело чудища: плавники — см. {@link #CLAWS}. */
    public static final String FINS = "monster-fins";

    /**
     * Ячейка проекта чудища.
     * <p>
     * Шесть ячеек (1…6) заняты игроком, нулевая — гражданскими кораблями, −1…−4 —
     * платформами обороны. Чудищу отведена своя, чтобы его проект не мог попасть ни в
     * окно дизайна, ни в список стройки: они смотрят на ячейки с первой.
     */
    public static final int DESIGN_SLOT = -20;

    private final ShipCatalog shipCatalog;
    private final ShipDesignRules shipDesignRules;

    public MonsterBattleRules(ShipCatalog shipCatalog, ShipDesignRules shipDesignRules) {
        this.shipCatalog = shipCatalog;
        this.shipDesignRules = shipDesignRules;
    }

    /** Тело этого чудища из справочника кораблей. */
    public ShipHull hull(SpaceMonster kind) {
        return shipCatalog.monsterHull(kind.getHullCode());
    }

    /** Что чудище несёт — состав оригинала из справочника (п. 11.1). */
    public List<ShipDesignRules.Item> items(SpaceMonster kind) {
        return shipCatalog.monsterLoadout(kind.getHullCode());
    }

    /** Характеристики целого чудища — по ним считаются и сила, и рана. */
    public ShipStats stats(SpaceMonster kind) {
        return shipDesignRules.stats(hull(kind), items(kind), RaceEffects.NONE);
    }

    /** Сила целого чудища: {@code ShipDesignRules.power} его состава — та же мера, что у флота. */
    public Integer fullStrength(SpaceMonster kind) {
        return shipDesignRules.power(stats(kind));
    }

    /** Прочность и броня, с которыми чудище выходит на поле. */
    public record Body(Integer structure, Integer armour) {
    }

    /**
     * С каким телом раненое чудище выходит на поле: доля прочности и брони, равная доле
     * оставшейся силы. Целое — с полным телом; хоть единица прочности остаётся всегда: живое
     * чудище на поле не может выйти мёртвым.
     */
    public Body woundedBody(SpaceMonster kind, Integer strength) {
        ShipStats full = stats(kind);
        int whole = kind.getStrength();
        int left = Math.max(1, Math.min(whole, strength == null ? whole : strength));
        return new Body(Math.max(1, (int) ((long) full.structure() * left / whole)),
                (int) ((long) full.armour() * left / whole));
    }

    /**
     * Прочность и броня целого тела по прежним когтям — бои, начатые до 22.10.2026: их корабль вышел
     * на поле прежним телом (амёба 150 прочности и шкура 12 на множитель 3 …), а справочник тела с тех
     * пор другой, и мерить такой бой новым телом значило бы ранить чудище, которого никто не ранил.
     */
    private static final java.util.Map<SpaceMonster, Integer> LEGACY_WHOLE = java.util.Map.of(
            SpaceMonster.AMOEBA, 150 + 12 * 3, SpaceMonster.CRYSTAL, 300 + 12 * 4,
            SpaceMonster.EEL, 380 + 12 * 4, SpaceMonster.HYDRA, 560 + 12 * 5,
            SpaceMonster.DRAGON, 900 + 12 * 6, SpaceMonster.GUARDIAN, 1600 + 12 * 8);

    /**
     * Целое тело того проекта, которым чудище дралось (прочность с бронёй): по прежним когтям — тело
     * тех времён ({@link #LEGACY_WHOLE}), иначе — нынешнее по составу.
     */
    public Integer wholeOf(SpaceMonster kind, List<ShipDesignRules.Item> fought) {
        if (fought.stream().anyMatch(item -> CLAWS.equals(item.component().code()))) {
            return LEGACY_WHOLE.get(kind);
        }
        ShipStats full = shipDesignRules.stats(hull(kind), fought, RaceEffects.NONE);
        return full.structure() + full.armour();
    }

    /**
     * Сила, с которой чудище остаётся после боя: доля уцелевшего тела от целого — от ПОЛНОЙ силы
     * чудища, а не от той, с какой оно вышло: раненое вышло уже с урезанным телом
     * ({@link #woundedBody}), и счёт от раненой силы снял бы рану дважды.
     * <p>
     * Разбитое наголову отдаёт ноль — тогда его в системе больше нет.
     *
     * @param wholeBody прочность с бронёй целого тела того проекта, которым чудище дралось
     *                  ({@link #wholeOf})
     */
    public Integer leftAfter(SpaceMonster kind, Integer wholeBody, Integer structureLeft, Integer armourLeft) {
        int whole = Math.max(1, wholeBody);
        int left = Math.max(0, structureLeft) + Math.max(0, armourLeft);
        if (left <= 0) {
            return 0;
        }
        return Math.max(1, (int) Math.min(kind.getStrength(), (long) kind.getStrength() * left / whole));
    }
}
