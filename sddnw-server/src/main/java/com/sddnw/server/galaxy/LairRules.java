package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.MineralRichness;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.PlanetSize;
import com.sddnw.server.domain.enums.StarColor;
import com.sddnw.server.service.PopulationCalculator;

import java.util.Comparator;
import java.util.Set;

/**
 * Что стережёт чудище — п. 11.1. Правило хозяина проекта 30.12.2026: охраняется только
 * достойное охраны, и планка — АБСОЛЮТНАЯ, а не «ценнее средней системы»: угорь, стороживший
 * большую земную бедную планету, сторожил ровно ничего — бой с ним не окупался, и игрок
 * правильно его обходил.
 * <p>
 * Минимум охраняемого — как в MOO II (1.50 Manual, «upgrade_star_guarded_by_monster ...
 * causes corresponding planet upgrades and specials»: охраняемой планете генератор сам
 * добавляет качества и особенность): планета не меньше большой, климат от болота до Гайи
 * (болото, засушливая, океан, земная), недра богатые или сверхбогатые, и при них золотая
 * либо самоцветная жила; либо планета с туземцами. Охраняемой такая планета может и
 * СТАТЬ: генератор поднимает лучшую пригодную планету системы до этой планки — размер,
 * климат и недра по одному шагу и жила сверху, — как в оригинале, где охраняемые богатые
 * миры «Arid or lower climate» получают терран и особенность. Приводить негде (одни
 * газовые гиганты) — чудище в систему не садится вовсе.
 * <p>
 * Прежняя мера (22.10.2026) — «ценнее средней системы галактики» с переселением чудищ из
 * бедных систем в богатые — ушла: относительная планка пропускала большую земную бедную
 * (вместимость у неё высокая), и хозяин задал абсолютную.
 */
public final class LairRules {

    /** Климаты охраняемого: от болота до Гайи — засушливая и океан входят, тундра и пустыня нет. */
    static final Set<PlanetClimate> GUARDED_CLIMATES =
            Set.of(PlanetClimate.SWAMP, PlanetClimate.ARID, PlanetClimate.OCEAN, PlanetClimate.TERRAN,
                    PlanetClimate.GAIA);

    /** Сколько стоит находка на планете — золото, самоцветы, артефакты, туземцы: как ещё несколько жителей. */
    static final int FIND_VALUE = 20;

    /** Прибавка к выработке рабочего в оценке: житель кормит и учит и на бедных недрах. */
    static final int BASE_YIELD = 2;

    private LairRules() {
    }

    /** Ценность планеты: вместимость × (выработка рабочего + 2) + находка. Непригодная — ноль. */
    public static int planetValue(PlanetEntity planet) {
        int population = planet.getMaxPopulation() == null ? 0 : planet.getMaxPopulation();
        int yield = planet.getMinerals() == null ? 0 : planet.getMinerals().getProductionPerWorker();
        return population * (yield + BASE_YIELD) + (planet.getFind() != null ? FIND_VALUE : 0);
    }

    /** Планета проходит минимум охраняемого: богатый благополучный мир с денежной жилой — или туземцы, или осколок. */
    static boolean guarded(PlanetEntity planet) {
        if (planet.getFind() == PlanetFind.NATIVES || planet.getFind() == PlanetFind.SPLINTER_COLONY) {
            return true;
        }
        return planet.getPlanetSize() != null && planet.getPlanetSize().ordinal() >= PlanetSize.LARGE.ordinal()
                && GUARDED_CLIMATES.contains(planet.getClimate())
                && planet.getMinerals() != null
                && planet.getMinerals().ordinal() >= MineralRichness.RICH.ordinal()
                && (planet.getFind() == PlanetFind.GOLD_DEPOSITS || planet.getFind() == PlanetFind.GEM_DEPOSITS);
    }

    /** Система уже охраняемого сорта: хоть одна её планета проходит минимум. */
    public static boolean guarded(StarSystemEntity system) {
        return system.getPlanets().stream().anyMatch(LairRules::guarded);
    }

    /**
     * Обеспечивает системе планету охраняемого сорта — правило хозяина 30.12.2026.
     * <p>
     * Уже проходящая планета — ничего не меняется (туземцев не перекрашивают). Иначе лучшая
     * пригодная планета поднимается до планки: размер до большого, климат до земного, недра
     * до богатых, сверху золотая жила, вместимость пересчитывается. Пригодной планеты нет —
     * {@code false}, и чудище в систему не садится вовсе.
     * <p>
     * <b>У красной звезды логово не приводится</b> (п. 132: у неё богатых недр «нет вовсе» —
     * самая ясная примета цвета), иначе первый же сторож завёл бы у красной звезды богатую
     * планету, и примета перестала бы быть приметой. Охраняется у красной только готовое —
     * туземцы, которых находки цвету не подчиняются.
     *
     * @return есть ли системе что сторожить
     */
    public static boolean ensureGuarded(StarSystemEntity system, PopulationCalculator population) {
        if (guarded(system)) {
            return true;
        }
        if (system.getStarColor() == StarColor.RED) {
            return false;
        }
        PlanetEntity lair = system.getPlanets().stream()
                .filter(planet -> planet.getClimate() != null && Boolean.TRUE.equals(planet.getClimate().getColonizable()))
                .max(Comparator.comparingInt(LairRules::planetValue))
                .orElse(null);
        if (lair == null) {
            return false;
        }
        // Каждый шаг — только до планки: планета покрупнее, получше климатом или побогаче
        // недрами не трогается вовсе, а отстающая подтягивается ровно до минимума.
        if (lair.getPlanetSize() == null || lair.getPlanetSize().ordinal() < PlanetSize.LARGE.ordinal()) {
            lair.setPlanetSize(PlanetSize.LARGE);
        }
        if (!GUARDED_CLIMATES.contains(lair.getClimate())) {
            lair.setClimate(PlanetClimate.TERRAN);
        }
        if (lair.getMinerals() == null || lair.getMinerals().ordinal() < MineralRichness.RICH.ordinal()) {
            lair.setMinerals(MineralRichness.RICH);
        }
        if (lair.getFind() == null) {
            lair.setFind(PlanetFind.GOLD_DEPOSITS);
        }
        lair.setMaxPopulation(population.maxPopulation(lair.getPlanetSize(), lair.getClimate()));
        return true;
    }
}
