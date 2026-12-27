package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Что стережёт чудище — п. 11.1 (решение хозяина проекта 22.10.2026): только то, что стоит
 * охранять, — систему, лучшая планета которой ценнее, чем в средней системе галактики.
 * <p>
 * Прежде чудище садилось жребием в любую систему с планетами, и дракон мог сторожить пару
 * астероидов: бой ради такой системы не окупался ничем, и игрок правильно его обходил. Смысл
 * сторожа — хорошая планета за его спиной (так в MOO II: чудища сидят у ценных миров), поэтому
 * чудище, выпавшее бедной системе, переселяется в богатую свободную, а если таких не осталось —
 * не ставится вовсе.
 * <p>
 * <b>Ценность планеты — реконструкция:</b> сколько на ней жителей поместится, умноженное на то,
 * сколько каждый даст (выработка рабочего по недрам плюс два — пища и наука не зависят от недр), и
 * находка сверху. Числа MOO II такой меры не публиковала; важен лишь порядок «большой богатый мир
 * дороже маленького бедного».
 */
public final class LairRules {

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

    /** Ценность системы — её лучшая планета: чудище стережёт именно её. */
    public static int systemValue(StarSystemEntity system) {
        return system.getPlanets().stream().mapToInt(LairRules::planetValue).max().orElse(0);
    }

    /**
     * Переселяет чудищ из бедных систем в богатые — п. 11.1.
     * <p>
     * Богатая — ценнее средней по всем {@code candidates} (системам, где чудище вообще могло
     * сесть). Чудище бедной системы уходит в случайную богатую свободную; не осталось таких —
     * снимается. Особая звезда в кандидаты не входит: её Страж сторожит по своему правилу.
     *
     * @param random свой жребий, а не жребий галактики: переселение не должно сдвигать планеты и
     *               звёзды, разыгранные после него, — галактика того же зерна остаётся той же
     */
    public static void relocate(List<StarSystemEntity> candidates, Random random) {
        if (candidates.isEmpty()) {
            return;
        }
        double average = candidates.stream().mapToInt(LairRules::systemValue).average().orElse(0);
        List<StarSystemEntity> free = new ArrayList<>(candidates.stream()
                .filter(system -> system.getMonster() == null && systemValue(system) > average)
                .sorted(Comparator.comparing(StarSystemEntity::getName))
                .toList());
        for (StarSystemEntity poor : candidates.stream()
                .filter(system -> system.getMonster() != null && systemValue(system) <= average)
                .sorted(Comparator.comparing(StarSystemEntity::getName))
                .toList()) {
            if (!free.isEmpty()) {
                StarSystemEntity rich = free.remove(random.nextInt(free.size()));
                rich.setMonster(poor.getMonster());
                rich.setMonsterStrength(poor.getMonsterStrength());
            }
            poor.setMonster(null);
            poor.setMonsterStrength(null);
        }
    }
}
