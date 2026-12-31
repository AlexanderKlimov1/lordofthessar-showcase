package com.sddnw.server.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sddnw.server.config.GameProperties;
import com.sddnw.server.domain.ShipHull;
import com.sddnw.server.domain.ShipStats;
import com.sddnw.server.domain.enums.ShipComponentSlot;
import com.sddnw.server.domain.enums.ShipEffectType;
import com.sddnw.server.domain.enums.SpaceMonster;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Из чего чудище собрано для тактического боя — п. 8, п. 11.1.
 * <p>
 * Две главные проверки. <b>Состав — оригинала</b>: прочность, боевая скорость, BA, BD и стволы
 * сверены с листом monsters таблиц патча 1.50 (числа ниже переписаны оттуда, а не из справочника).
 * <b>Сила — от состава</b>: игра отвечает на вопрос «силён ли дракон» двумя путями — быстрым боём
 * на подлёте (сила против силы) и тактическим полем, — и разойдись эти два ответа, один и тот же
 * дракон был бы разным в зависимости от того, кто к нему прилетел. Ошибка эта не падает и на
 * экране не видна: заметить её можно было бы только замером через месяц.
 */
class MonsterBattleRulesTest {

    private final ShipCatalog catalog = new ShipCatalog(
            new GameProperties(8, 4, 1.5, "star-names.txt",
                    "../resources/Technologies/tech.json",
                    "../resources/Buildings/buildings.json",
                    "../resources/Races/race-traits.json",
                    "../resources/Ships/ship-components.json",
                    "../resources/Leaders/leaders.json"),
            new ObjectMapper());

    private final ShipDesignRules shipDesignRules = new ShipDesignRules();
    private final MonsterBattleRules rules = new MonsterBattleRules(catalog, shipDesignRules);

    /**
     * Сторож системы оригинала (system-вариант, значения по умолчанию патча 1.50): прочность, боевая
     * скорость, BA, BD. Тела — крейсеры (hull_size 2), и BD сверх обычного крейсера с ядерным
     * двигателем (6 × 5 = 30) — защита движителя.
     */
    private record Original(int structure, int combatSpeed, int beamAttack, int beamDefense) {
    }

    private static final Map<SpaceMonster, Original> MOO2 = Map.of(
            SpaceMonster.AMOEBA, new Original(400, 8, 50, 40),
            SpaceMonster.EEL, new Original(300, 24, 100, 120),
            SpaceMonster.CRYSTAL, new Original(500, 12, 125, 60),
            SpaceMonster.HYDRA, new Original(500, 8, 50, 40),
            SpaceMonster.DRAGON, new Original(500, 20, 125, 100));

    /** BD обычного крейсера с ядерным двигателем в MOO II: его размер у нас уже в шансе попадания. */
    private static final int CRUISER_BASE_DEFENSE = 30;

    @Test
    @DisplayName("У каждого чудища есть своё тело, и в списки кораблей оно не попадает")
    void everyMonsterHasABody() {
        for (SpaceMonster kind : SpaceMonster.all()) {
            ShipHull body = rules.hull(kind);
            assertTrue(Boolean.TRUE.equals(body.monster()),
                    "тело чудища обязано быть помечено в справочнике: " + kind);
            assertTrue(rules.items(kind).stream().allMatch(item -> item.component() != null),
                    "состав чудища собирается из справочника: " + kind);
        }
        // Тела и части чудищ прячет сам справочник: иначе тело дракона встало бы в окно
        // дизайна, а дыхание — в список изученного оружия (платформы так просачивались дважды).
        assertFalse(catalog.hulls().stream().anyMatch(hull -> Boolean.TRUE.equals(hull.monster())));
        assertFalse(catalog.components().stream()
                .anyMatch(component -> Boolean.TRUE.equals(component.monster())));
    }

    @Test
    @DisplayName("Сила чудища — сила его состава, тем же мерилом, что и флот")
    void strengthIsThePowerOfTheBody() {
        // Все расхождения разом: правка состава сдвигает силу не одному чудищу.
        String mismatches = SpaceMonster.all().stream()
                .filter(kind -> !rules.fullStrength(kind).equals(kind.getStrength()))
                .map(kind -> kind + " " + kind.getStrength() + " → " + rules.fullStrength(kind))
                .collect(java.util.stream.Collectors.joining(", "));
        assertEquals("", mismatches, "сила в SpaceMonster обязана совпадать с силой состава");
    }

    @Test
    @DisplayName("Прочность, скорость, BA и BD сторожей — как в таблицах патча MOO II 1.50")
    void bodiesFollowTheOriginal() {
        MOO2.forEach((kind, original) -> {
            ShipStats stats = rules.stats(kind);
            ShipHull hull = rules.hull(kind);
            assertEquals(original.structure(), stats.structure() + stats.armour(), kind + ": прочность");
            assertEquals(original.combatSpeed(), stats.combatSpeed(), kind + ": боевая скорость");
            int beamAttack = rules.items(kind).stream()
                    .filter(item -> item.component().slot() == ShipComponentSlot.COMPUTER)
                    .mapToInt(item -> item.component().amount(ShipEffectType.ATTACK_PERCENT))
                    .sum();
            assertEquals(original.beamAttack(), beamAttack, kind + ": BA компьютера");
            assertEquals(original.beamDefense() - CRUISER_BASE_DEFENSE, stats.defense() - hull.evasion(),
                    kind + ": BD сверх обычного крейсера");
            assertEquals(40, hull.hitChancePercent(), kind + ": тело — крейсер оригинала");
        });
    }

    @Test
    @DisplayName("Оружие сторожей — оригинала: число стволов, урон, «всегда попадает»")
    void weaponsFollowTheOriginal() {
        assertEquals(50, damageOf(SpaceMonster.AMOEBA, "caustic-slime"));
        assertEquals(40, damageOf(SpaceMonster.EEL, "plasma-flux"));
        assertEquals(80, damageOf(SpaceMonster.CRYSTAL, "crystal-ray"));
        assertEquals(3, countOf(SpaceMonster.HYDRA, "plasma-breath"));
        assertEquals(8, countOf(SpaceMonster.DRAGON, "phasor-eye"));
        assertEquals(300, damageOf(SpaceMonster.DRAGON, "dragon-breath"));
        assertEquals(1, catalog.component("dragon-breath").amount(ShipEffectType.ALWAYS_HITS));
        assertEquals(1, catalog.component("plasma-breath").amount(ShipEffectType.ALWAYS_HITS));
        // Фазерные глаза дракона — ближняя оборона (PD в config.json патча): вдвое слабее.
        assertEquals(5, rules.items(SpaceMonster.DRAGON).stream()
                .filter(item -> item.component().code().equals("phasor-eye"))
                .findFirst().orElseThrow().damage());
        // Угорь и Страж несут поле молний, гидра — энергопоглотитель (особые системы 19 и 10).
        assertEquals(1, countOf(SpaceMonster.EEL, "lightning-field"));
        assertEquals(1, countOf(SpaceMonster.HYDRA, "energy-absorber"));
        assertEquals(1, countOf(SpaceMonster.GUARDIAN, "lightning-field"));
    }

    @Test
    @DisplayName("Страж — титан в ксентрониевой броне со щитом V класса, как в оригинале")
    void guardianFollowsTheOriginal() {
        ShipStats stats = rules.stats(SpaceMonster.GUARDIAN);
        // Титан оригинала: 80 прочности и 80 брони, ксентроний — вдесятеро (+900 %).
        assertEquals(800, stats.structure());
        assertEquals(800, stats.armour());
        assertEquals(5, stats.shieldClass());
        // Боевые надбавки оригинала: Beam Attack +175, Missile Evasion 125 %.
        assertEquals(175, rules.items(SpaceMonster.GUARDIAN).stream()
                .mapToInt(item -> item.component().amount(ShipEffectType.ATTACK_PERCENT) * item.count()).sum());
        assertEquals(125, stats.missileEvasion());
        assertEquals(80, rules.hull(SpaceMonster.GUARDIAN).hitChancePercent());
        assertEquals(2, countOf(SpaceMonster.GUARDIAN, "death-ray"));
        assertEquals(10, countOf(SpaceMonster.GUARDIAN, "particle-beam"));
        assertEquals(2, countOf(SpaceMonster.GUARDIAN, "plasma-torpedo"));
        // Моды и счёт — строка «Orion's Guardian design» патча 1.50 (сверено 30.12.2026):
        // смерть-рей тяжёлый БЕЗ непрерывного, лучи ближней обороны БЕЗ щитопробития,
        // торпеды обволакивающие, сжимальник пространства вдвойне («hv», «pd»,
        // «env,eccm,ovr», weapon_5 amount 2).
        assertEquals(java.util.List.of("heavy-mount"), modsOf(SpaceMonster.GUARDIAN, "death-ray"));
        assertEquals(java.util.List.of("point-defense"), modsOf(SpaceMonster.GUARDIAN, "particle-beam"));
        assertEquals(java.util.List.of("enveloping", "eccm", "overloaded"),
                modsOf(SpaceMonster.GUARDIAN, "plasma-torpedo"));
        assertEquals(2, countOf(SpaceMonster.GUARDIAN, "spatial-compressor"));
    }

    @Test
    @DisplayName("Раненое чудище выходит на поле с урезанным телом, но со всеми стволами")
    void woundedMonsterKeepsItsWeapons() {
        SpaceMonster dragon = SpaceMonster.DRAGON;
        MonsterBattleRules.Body whole = rules.woundedBody(dragon, dragon.getStrength());
        MonsterBattleRules.Body wounded = rules.woundedBody(dragon, dragon.getStrength() / 4);
        assertEquals(500, whole.structure());
        assertTrue(Math.abs(wounded.structure() - 125) <= 1,
                "четверть силы — четверть тела: " + wounded.structure());
        assertTrue(rules.woundedBody(dragon, 1).structure() >= 1,
                "живое чудище не выходит на поле мёртвым");
    }

    @Test
    @DisplayName("После боя сила чудища — доля уцелевшего тела от полной силы")
    void strengthLeftFollowsTheBody() {
        SpaceMonster kind = SpaceMonster.HYDRA;
        Integer strength = kind.getStrength();
        ShipStats full = rules.stats(kind);
        Integer whole = rules.wholeOf(kind, rules.items(kind));

        assertEquals(strength, rules.leftAfter(kind, whole, full.structure(), full.armour()),
                "целое чудище остаётся при своей силе");
        assertEquals(0, rules.leftAfter(kind, whole, 0, 0), "разбитое наголову не остаётся вовсе");
        assertEquals(strength / 2, rules.leftAfter(kind, whole, full.structure() / 2, full.armour() / 2),
                "полтела — половина силы");
    }

    @Test
    @DisplayName("Бой, начатый прежними когтями, мерится прежним телом — целая амёба остаётся целой")
    void legacyBattleIsMeasuredByTheLegacyBody() {
        List<ShipDesignRules.Item> legacy = List.of(
                new ShipDesignRules.Item(catalog.component(MonsterBattleRules.FINS), 1),
                new ShipDesignRules.Item(catalog.component(MonsterBattleRules.HIDE), 1),
                new ShipDesignRules.Item(catalog.component(MonsterBattleRules.CLAWS), 5));
        Integer whole = rules.wholeOf(SpaceMonster.AMOEBA, legacy);
        assertEquals(150 + 36, whole);
        assertEquals(SpaceMonster.AMOEBA.getStrength(), rules.leftAfter(SpaceMonster.AMOEBA, whole, 150, 36));
    }

    @Test
    @DisplayName("Прежние части чудищ остаются в справочнике — по ним собраны проекты сыгранных боёв")
    void legacyPartsAreStillReachableByCode() {
        assertEquals(List.of("monster-claws", "monster-hide", "monster-fins"),
                List.of(catalog.component(MonsterBattleRules.CLAWS).code(),
                        catalog.component(MonsterBattleRules.HIDE).code(),
                        catalog.component(MonsterBattleRules.FINS).code()));
    }

    private int damageOf(SpaceMonster kind, String code) {
        return catalog.component(code).amount(ShipEffectType.WEAPON_DAMAGE) * countOf(kind, code);
    }

    private int countOf(SpaceMonster kind, String code) {
        return rules.items(kind).stream()
                .filter(item -> item.component().code().equals(code))
                .mapToInt(ShipDesignRules.Item::count)
                .sum();
    }

    /** Коды модов одного ствола чудища — в том порядке, в каком они записаны в составе. */
    private java.util.List<String> modsOf(SpaceMonster kind, String code) {
        return rules.items(kind).stream()
                .filter(item -> item.component().code().equals(code))
                .findFirst().orElseThrow()
                .modifications().stream()
                .map(mod -> mod.code())
                .toList();
    }
}
