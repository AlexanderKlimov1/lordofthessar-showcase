package com.sddnw.server.galaxy;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.GalaxySize;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.SpaceMonster;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Осколки колоний — малые поселения чужой расы, живущие на планетах сами по себе.
 * <p>
 * Правило хозяина 30.12.2026: осколков раздаётся СЧЁТОМ от размера галактики — по одному
 * на маленькую, два на среднюю, три на большую и четыре на огромную, — а не долей планет,
 * как прочие находки. В оригинале сплинтер-миры ВСЕГДА под сторожем: «No splinter worlds
 * unless there is a monster guarding it» (1.50 Manual, mapgen /nosplint), и здесь то же:
 * каждый осколок охраняется чудищем НЕ СЛАБЕЕ УГРЯ — по слову хозяина. Слабейшего сторожа
 * осколок заменяет, сильнейшего не трогает: дракон при осколке не хуже угря.
 * <p>
 * Осколок не занимает чужого: планета для него выбирается БЕЗ находки (жила, туземцы и
 * артефакты уже делают планету ценной — осколок не должен их затирать) и с вместимостью
 * не меньше четырёх — как туземцам, иначе расе с обычными пределами некуда их селить.
 */
public final class SplinterRules {

    /** Сколько жителей осколка вливается в колонию при её основании — реконструкция «small population». */
    public static final int JOINING_COLONISTS = 4;

    /**
     * Счёт осколков по размеру галактики — правило хозяина 30.12.2026:
     * «по 1 для маленькой галактики, 2 для средней, 3 для большой и 4 для огромной».
     */
    private static final Map<GalaxySize, Integer> COUNT_BY_SIZE = Map.of(
            GalaxySize.SMALL, 1,
            GalaxySize.MEDIUM, 2,
            GalaxySize.LARGE, 3,
            GalaxySize.HUGE, 4);

    private SplinterRules() {
    }

    /** Сколько осколков в галактике этого размера. */
    public static int count(GalaxySize size) {
        return COUNT_BY_SIZE.getOrDefault(size, 1);
    }

    /**
     * Чудища охраны осколка — бродяги не слабее угря, с прежними весами жребия.
     * <p>
     * Амёба (510) слабее угря (600) и в охрану не попадает: осколок — находка, за которой
     * идут с боем, и сторож «почти как угорь» обесценил бы обещание.
     */
    private static List<SpaceMonster> guards() {
        return SpaceMonster.roamers().stream()
                .filter(kind -> kind.getStrength() >= SpaceMonster.EEL.getStrength())
                .toList();
    }

    /**
     * Раскладывает осколки по системам: {@code count} штук в разные системы из кандидатов,
     * каждая — под охраной не слабее угря.
     * <p>
     * Кандидаты — системы вдали от стартов (не родные, не первый круг), не особая звезда.
     * Система без годной планеты пропускается: осколок должен где-то жить. Сторож ставится
     * жребием из {@link #guards()}, уже стоящий слабейший заменяется тем же жребием, а
     * сильнейший остаётся. Не хватило кандидатов — осколков будет меньше счёта: галактика
     * теснее правила.
     *
     * @param random свой жребий, а не жребий галактики: раскладка осколков не должна сдвигать
     *               планеты и звёзды, разыгранные до неё, — галактика того же зерна остаётся
     *               той же, что без осколков
     */
    public static void place(List<StarSystemEntity> candidates, int count, Random random) {
        List<StarSystemEntity> free = new ArrayList<>(candidates);
        int placed = 0;
        while (placed < count && !free.isEmpty()) {
            StarSystemEntity system = free.remove(random.nextInt(free.size()));
            PlanetEntity planet = system.getPlanets().stream()
                    .filter(one -> one.getClimate() != null && Boolean.TRUE.equals(one.getClimate().getColonizable())
                            && one.getFind() == null && PlanetFind.SPLINTER_COLONY.fits(one.getMaxPopulation()))
                    .findFirst()
                    .orElse(null);
            // Система без годной планеты просто пропускается: осколок должен где-то жить,
            // и число попыток ограничено самими кандидатами — free пустеет.
            if (planet == null) {
                continue;
            }
            planet.setFind(PlanetFind.SPLINTER_COLONY);
            if (system.getMonster() == null
                    || system.getMonsterStrength() < SpaceMonster.EEL.getStrength()) {
                List<SpaceMonster> guards = guards();
                int total = guards.stream().mapToInt(SpaceMonster::getWeight).sum();
                int roll = random.nextInt(total);
                SpaceMonster guard = guards.getLast();
                for (SpaceMonster kind : guards) {
                    roll -= kind.getWeight();
                    if (roll < 0) {
                        guard = kind;
                        break;
                    }
                }
                system.setMonster(guard);
                system.setMonsterStrength(guard.getStrength());
            }
            placed++;
        }
    }
}
