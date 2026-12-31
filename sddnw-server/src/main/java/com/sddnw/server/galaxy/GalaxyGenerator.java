package com.sddnw.server.galaxy;

import com.sddnw.server.config.GameProperties;
import com.sddnw.server.domain.enums.GalaxySize;
import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.PlanetClimate;
import com.sddnw.server.domain.enums.StarColor;
import com.sddnw.server.service.PopulationCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.sddnw.server.domain.enums.SpaceMonster;
import com.sddnw.server.domain.enums.PlanetFind;
import com.sddnw.server.domain.enums.GalaxyFeature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Генерация карты галактики — п. 3, п. 4.2, п. 4.2.1.
 * <p>
 * Галактика — прямоугольник {@code widthParsecs × heightParsecs}. Звёзды ставятся в три приёма:
 * <ol>
 *   <li>особая звезда — в центральной области (п. 4.2.1);</li>
 *   <li>родные звёзды империй, и вокруг каждой — один и тот же узор соседей
 *       ({@link HomeNeighbourhood}, 19.10.2026): узор задан дальностями топлива и поворачивается
 *       целиком, так что первые перелёты у всех империй одинаковы;</li>
 *   <li>остальные звёзды — бросками в случайные точки вне пустой округи родных звёзд и не ближе
 *       {@link GameProperties#minStarDistanceParsecs()} друг к другу.</li>
 * </ol>
 * Прежде звёзды ставились сеткой клеток, а родные выбирались потом из готовой галактики; узор так
 * не получить — у случайной звезды окрестность какая выпадет. Поэтому родные звёзды теперь
 * заготовлены генератором (отметка {@code homeSlot}), а распределитель раздаёт именно их.
 * <p>
 * Всё тянется из одного {@code Random} от зерна партии: галактика обязана повторяться.
 */
@Component
public class GalaxyGenerator {

    private static final Logger log = LoggerFactory.getLogger(GalaxyGenerator.class);

    /** Доля стороны галактики, в пределах которой от центра размещается особая звезда. */
    private static final double SPECIAL_STAR_CENTRAL_FRACTION = 0.1;

    /**
     * Доля высоты галактики, которую нижний ряд звёзд оставляет свободной под свои подписи:
     * подпись рисуется под звездой и не должна выходить за нижнюю границу поля (п. 11.3).
     */
    private static final double BOTTOM_LABEL_ROOM = 0.05;

    /** Отступ звезды от левого, правого и верхнего края поля в парсеках. */
    private static final double EDGE_PARSECS = 0.5;

    /**
     * Сколько раз заново раскладывать особую и родные звёзды, если узоры встали не все. Жребий у
     * каждой попытки свой, а выходит раскладка почти всегда с первой: карты рассчитаны на предел
     * империй ({@code GalaxySize.getMaxEmpires()}) с запасом.
     */
    private static final int LAYOUT_ATTEMPTS = 30;

    /** Сколько поворотов узора пробовать у одной точки, прежде чем перейти к следующей. */
    private static final int ROTATIONS = 24;

    /** Шаг точек-кандидатов под родную звезду в парсеках. */
    private static final double HOME_CANDIDATE_STEP = 1.0;

    /**
     * Ближе этого родные звёзды тесного старта не встают (гостевая партия, backlog-promo, пункт 5).
     * Тесный старт ставит каждую следующую родную звезду БЛИЖАЙШЕЙ, где её узор ещё встаёт, а пустая
     * округа у него узкая ({@link HomeNeighbourhood#CLOSE_CLEAR_PARSECS}, 20.10.2026, решение хозяина
     * проекта): с широкой дома расходились на двенадцать с лишним парсеков, и гость знакомился с
     * соседом к 83–102-му ходу вместо 33–67-го. Восемь — чуть больше ближнего соседа узора и узкой
     * округи вместе (3,4 + 4,5).
     */
    static final double CLOSE_START_MIN_PARSECS = 8.0;

    /**
     * Желанные промежутки между случайными звёздами, от широкого к узкому: сперва звёзды
     * разносятся широко, чтобы карта не сбивалась в кучи, а где места не хватило, промежуток
     * сужается до наименьшего законного ({@link GameProperties#minStarDistanceParsecs()}).
     */
    private static final double[] FILL_SPACINGS = {4.0, 3.0, 2.2};

    /** Бросков на звезду при каждом промежутке. */
    private static final int FILL_THROWS_PER_STAR = 300;

    /**
     * Шаг координатной сетки — десятая доля парсека (п. 4.2).
     * <p>
     * Целыми парсеками звёзды не расставить: в галактике Small 20×14 парсеков целых точек
     * всего 280 на три десятка звёзд, и они легли бы заметной решёткой. Десятая доля
     * парсека убирает решётку, а расстояния остаются теми же числами, какими меряется
     * дальность топлива.
     */
    private static final double COORDINATE_STEP = 0.1;

    private static final StarColor[] STAR_COLORS = StarColor.values();

    private final GameProperties gameProperties;
    private final StarNameCatalog starNameCatalog;
    private final PlanetGenerator planetGenerator;

    /** Считает вместимость приводимой к минимуму планеты-логова ({@link LairRules#ensureGuarded}). */
    private final PopulationCalculator populationCalculator;

    public GalaxyGenerator(GameProperties gameProperties,
                           StarNameCatalog starNameCatalog,
                           PlanetGenerator planetGenerator,
                           PopulationCalculator populationCalculator) {
        this.gameProperties = gameProperties;
        this.starNameCatalog = starNameCatalog;
        this.planetGenerator = planetGenerator;
        this.populationCalculator = populationCalculator;
    }

    /**
     * Строит звёздные системы галактики и привязывает их к игре.
     * Планеты создаются вместе с системами; сохранение — на вызывающей стороне.
     */
    public List<StarSystemEntity> generate(GameEntity game) {
        return generate(game, game.getTotalPlayers());
    }

    /**
     * То же, с числом империй: столько родных звёзд с узором окрестности заготовит генератор
     * ({@link HomeNeighbourhood}). Тесный старт гостевой партии ({@code game.close_start}) ставит
     * их ближе друг к другу.
     */
    public List<StarSystemEntity> generate(GameEntity game, Integer empires) {
        Random random = new Random(game.getSeed());
        StarNameCatalog.NamePicker names = starNameCatalog.picker(random);

        Layout layout = placeStars(game, empires, Boolean.TRUE.equals(game.getCloseStart()), random);
        List<Point> positions = layout.points();
        List<StarSystemEntity> systems = new ArrayList<>(positions.size());
        List<StarSystemEntity> splinterCandidates = new ArrayList<>();

        // Особая звезда занимает первую позицию — она выбрана в центральной области галактики,
        // за ней родные звёзды по местам.
        for (int i = 0; i < positions.size(); i++) {
            Point point = positions.get(i);
            boolean orion = i == 0;
            Integer homeSlot = i >= 1 && i <= layout.homes() ? i - 1 : null;

            StarSystemEntity system = new StarSystemEntity();
            system.setName(orion ? StarNameCatalog.SPECIAL_STAR : names.next());
            system.setXParsec(point.x());
            system.setYParsec(point.y());
            system.setStarColor(STAR_COLORS[random.nextInt(STAR_COLORS.length)]);
            system.setSpecial(orion);
            system.setHomeSlot(homeSlot);

            String feature = game.getGalaxyFeature();
            planetGenerator.populate(system, random,
                    GalaxyFeature.is(feature, GalaxyFeature.RUINS) ? GalaxyFeature.RUINS_FIND_PERCENT
                            : PlanetFind.SHARE_PERCENT);
            if (!orion && GalaxyFeature.is(feature, GalaxyFeature.POOR)) {
                impoverish(system, random);
            }
            if (orion && Boolean.TRUE.equals(game.getWardenholdVictory())) {
                settleableWardenhold(system);
            }
            // Первый круг окрестности и сами родные звёзды чудищ не получают: звезда, до которой
            // долетает стартовое топливо, не должна оказаться логовом (HomeNeighbourhood).
            if (homeSlot == null && !layout.firstRing().contains(i)) {
                settleMonster(system, orion, random,
                        GalaxyFeature.is(feature, GalaxyFeature.LAIRS) ? GalaxyFeature.LAIRS_MONSTER_PERCENT
                                : MONSTER_SHARE_PERCENT);
                // Осколкам — те же границы, что чудищам: подальше от стартов, не особая звезда
                // (SplinterRules ниже), и годная планета им нужна не меньше, чем сторожам.
                if (!orion && !system.getPlanets().isEmpty()) {
                    splinterCandidates.add(system);
                }
            }
            // Связь ставим напрямую: коллекция game.starSystems ленивая, а добавление
            // в неё уже управляемой игры привело бы к merge-копиям вместо persist.
            system.setGame(game);
            systems.add(system);
        }

        // Осколки колоний (правило хозяина 30.12.2026): счётом от размера галактики, каждый
        // под охраной не слабее угря. Жребий свой, от зерна: раскладка осколков не сдвигает
        // розыгрыш, что был до неё, — галактика того же зерна без осколков была той же.
        SplinterRules.place(splinterCandidates, SplinterRules.count(game.getGalaxySize()),
                new Random(game.getSeed() ^ SPLINTER_SEED_SALT));

        log.debug("Сгенерирована галактика {}×{} парсеков: {} систем, {} планет",
                game.getWidthParsecs(), game.getHeightParsecs(), systems.size(),
                systems.stream().mapToInt(s -> s.getPlanets().size()).sum());
        return systems;
    }



    /**
     * Доля систем галактики, которые стережёт чудище, — реконструкция (п. 11.1).
     * <p>
     * MOO II числа не публиковала. Пятая часть: чудища должны попадаться на каждом
     * направлении расселения, иначе их не заметишь вовсе, — и при этом оставлять империи
     * достаточно чистых звёзд, чтобы партия не встала на первом же ходу.
     */
    private static final int MONSTER_SHARE_PERCENT = 20;

    /** Соль жребия осколков колоний ({@link SplinterRules#place}): свой поток чисел, от того же зерна. */
    private static final long SPLINTER_SEED_SALT = 0x53504C4EL;

    /**
     * Ставит в систему чудище — п. 11.1.
     * <p>
     * <b>Особую звезду стережёт Страж, и всегда</b> — п. 4.2.1. Так в первоисточнике, и
     * оттуда же смысл: звезду не находят, её берут боем, а за боем стоит награда — клад
     * из трёх технологий ({@link com.sddnw.server.service.SpecialStarReward}). Без стража
     * Wardenhold была бы просто звездой с хорошим именем.
     * <p>
     * <b>Родная звезда чудищу не достаётся:</b> империи расставляются позже
     * ({@link HomeworldAllocator}), и чудище в родной системе заперло бы игрока с первого
     * хода. Особая звезда в родные не попадает вовсе (там свой отбор), а выбранные системы
     * распределитель чистит сам.
     * <p>
     * Жребий берётся из того же {@code random}, что и вся галактика: партия обязана
     * повторяться до последнего числа.
     */
    /**
     * У Wardenhold есть где поселиться — п. 3, backlog-promo, пункт 3.
     * <p>
     * В партии, где побеждает удержание особой звезды, держат её КОЛОНИЕЙ с жителями
     * ({@code WardenholdRules}), а жребий планет мог оставить у неё один газовый гигант —
     * замер на зерне 11 так и вышел: Страж убит, а селиться некуда, и третий путь к победе
     * в этой галактике закрыт для всех. Поэтому, если пригодной планеты нет, первая планета
     * системы становится засушливой (Arid): мир средний, не подарок, но колонию держит.
     * <p>
     * Жребий здесь НЕ тратится: размер, недра и орбита остаются от чертежа, а климат
     * назначен, — и остальная галактика с тем же зерном выходит той же. В партиях без этого
     * условия галактика не меняется вовсе.
     */
    void settleableWardenhold(StarSystemEntity system) {
        boolean settleable = system.getPlanets().stream()
                .anyMatch(planet -> Boolean.TRUE.equals(planet.getClimate().getColonizable()));
        if (settleable || system.getPlanets().isEmpty()) {
            return;
        }
        PlanetEntity first = system.getPlanets().get(0);
        planetGenerator.apply(first, system.getName(), new PlanetGenerator.PlanetSpec(
                first.getOrbit(), first.getPlanetSize(), PlanetClimate.ARID, first.getMinerals()));
    }

    /**
     * Бедная галактика — field-backlog, пункт 94: половина плодородных миров (лучше бесплодного)
     * становится бесплодной, радиационной или ядовитой. Родных звёзд это не касается — их чертёж
     * один на партию и накладывается позже ({@code HomeworldAllocator}). Мир переписывается
     * чертежом, и вместе с плодородием уходит находка: на голой скале туземцев не бывает.
     */
    private void impoverish(StarSystemEntity system, Random random) {
        PlanetClimate[] harsh = {PlanetClimate.BARREN, PlanetClimate.RADIATED, PlanetClimate.TOXIC};
        for (PlanetEntity planet : system.getPlanets()) {
            PlanetClimate climate = planet.getClimate();
            if (!Boolean.TRUE.equals(climate.getColonizable())
                    || climate.ordinal() <= PlanetClimate.BARREN.ordinal()
                    || random.nextInt(100) >= GalaxyFeature.POOR_DOWNGRADE_PERCENT) {
                continue;
            }
            planetGenerator.apply(planet, system.getName(), new PlanetGenerator.PlanetSpec(
                    planet.getOrbit(), planet.getPlanetSize(), harsh[random.nextInt(harsh.length)],
                    planet.getMinerals()));
        }
    }

    void settleMonster(StarSystemEntity system, boolean special, Random random, int sharePercent) {
        if (special) {
            system.setMonster(SpaceMonster.GUARDIAN);
            system.setMonsterStrength(SpaceMonster.GUARDIAN.getStrength());
            return;
        }
        if (system.getPlanets().isEmpty()
                || random.nextInt(100) >= sharePercent) {
            return;
        }
        // Охраняется только достойное охраны (правило хозяина 30.12.2026, вслед за багом: угорь
        // стерёг большую земную бедную): системе нужно ЧТО сторожить — планету не меньше
        // «большой, от болота до Гайи, богатую, с золотой жилой» либо с туземцами, и лучшая
        // пригодная планета при необходимости поднимается до этой планки. Негде — чудище не
        // садится вовсе. Проверка жребия не ест: розыгрыш галактики после неё не сдвигается
        // больше, чем само новое правило того заслуживает.
        if (!LairRules.ensureGuarded(system, populationCalculator)) {
            return;
        }
        // Жребий берёт только бродяг: Стража сажает на особую звезду ветка special выше,
        // и выпадать ему ещё и случайным системам он не должен (30.12.2026, баг-репорт хозяина).
        List<SpaceMonster> kinds = SpaceMonster.roamers();
        int total = kinds.stream().mapToInt(SpaceMonster::getWeight).sum();
        int roll = random.nextInt(total);
        for (SpaceMonster kind : kinds) {
            roll -= kind.getWeight();
            if (roll < 0) {
                system.setMonster(kind);
                system.setMonsterStrength(kind.getStrength());
                return;
            }
        }
    }

    /**
     * Раскладка звёзд: точки по порядку (особая, родные, их узоры, случайные), сколько из них
     * родных и номера звёзд первого круга узоров.
     */
    record Layout(List<Point> points, Integer homes, Set<Integer> firstRing) {
    }

    /** Родная звезда с поставленным узором. */
    private record Home(Point point, List<Point> ring) {
    }

    /**
     * Раскладывает координаты звёзд: особая звезда в центре, родные с узором окрестности, потом
     * случайные. Узоры, вставшие не все, — повод разложить заново с новым жребием; не вышло и за
     * {@link #LAYOUT_ATTEMPTS} — берётся лучшая попытка, и в журнал ложится предупреждение.
     */
    Layout placeStars(GameEntity game, Integer empires, Boolean closeStart, Random random) {
        int width = game.getWidthParsecs();
        int height = game.getHeightParsecs();
        int starCount = game.getStarCount() + 1;
        double minDistance = gameProperties.minStarDistanceParsecs();
        int wanted = Math.max(0, Math.min(empires == null ? 0 : empires,
                (starCount - 1) / HomeNeighbourhood.starsPerEmpire()));

        // На огромной галактике (22.10.2026, решение хозяина проекта: «стартовые позиции должны быть распределены
        // равномерно и не слишком близко») перебираются ВСЕ попытки, и берётся та, где две ближайшие родные звезды
        // дальше всего друг от друга: первая звезда ставится жребием, и одна неудачная могла прижать к себе соседей.
        // На прочих размерах — первая полная, как прежде: их партии и прогоны держатся за свои зёрна.
        boolean spread = !Boolean.TRUE.equals(closeStart) && game.getGalaxySize() == GalaxySize.HUGE;
        Point special = null;
        List<Home> homes = List.of();
        double best = -1;
        for (int attempt = 0; attempt < LAYOUT_ATTEMPTS; attempt++) {
            Point candidate = specialPoint(width, height, random);
            List<Home> placed = placeHomes(candidate, wanted, closeStart, width, height, minDistance, random);
            double gap = spread ? closestHomes(placed) : 0;
            if (special == null || placed.size() > homes.size()
                    || (spread && placed.size() == homes.size() && gap > best)) {
                special = candidate;
                homes = placed;
                best = gap;
            }
            if (homes.size() == wanted && !spread) {
                break;
            }
        }
        if (homes.size() < wanted) {
            log.warn("Галактика {}×{} парсеков вместила узоры {} родных звёзд из {}",
                    width, height, homes.size(), wanted);
        }

        List<Point> points = new ArrayList<>(starCount);
        Set<Integer> firstRing = new HashSet<>();
        points.add(special);
        homes.forEach(home -> points.add(home.point()));
        for (Home home : homes) {
            for (int i = 0; i < home.ring().size(); i++) {
                if (HomeNeighbourhood.RING.get(i).ring() == 1) {
                    firstRing.add(points.size());
                }
                points.add(home.ring().get(i));
            }
        }
        List<Point> homePoints = homes.stream().map(Home::point).toList();
        fill(points, homePoints, starCount, width, height, minDistance, HomeNeighbourhood.clearParsecs(closeStart), random);
        if (points.size() < starCount) {
            log.warn("Галактика {}×{} парсеков вместила {} звёзд из {}", width, height, points.size(), starCount);
        }
        return new Layout(points, homes.size(), firstRing);
    }

    /** Расстояние между двумя ближайшими родными звёздами раскладки; одна звезда и меньше — ноль. */
    private static double closestHomes(List<Home> homes) {
        double closest = Double.MAX_VALUE;
        for (int i = 0; i < homes.size(); i++) {
            for (int j = i + 1; j < homes.size(); j++) {
                closest = Math.min(closest, distance(homes.get(i).point(), homes.get(j).point()));
            }
        }
        return homes.size() < 2 ? 0 : closest;
    }

    /** Особая звезда — в центральной области галактики (п. 4.2.1). */
    private Point specialPoint(int width, int height, Random random) {
        double halfX = width * SPECIAL_STAR_CENTRAL_FRACTION;
        double halfY = height * SPECIAL_STAR_CENTRAL_FRACTION;
        return new Point(round(width / 2.0 - halfX + random.nextDouble() * halfX * 2, width),
                round(height / 2.0 - halfY + random.nextDouble() * halfY * 2, height));
    }

    /**
     * Родные звёзды с узорами. Обычная расстановка — наибольшего удаления: каждая следующая там,
     * где до ближайшей занятой родной звезды дальше всего (восемь империй не сбиваются в угол).
     * Тесная — наоборот, ближайшая, но не ближе {@link #CLOSE_START_MIN_PARSECS}. Первая —
     * случайная. Точка годится, если узор вокруг неё встаёт хоть при одном повороте
     * ({@link #fitRing}); спор равных решает порядок кандидатов — он задан, а не выпал.
     */
    private List<Home> placeHomes(Point special, int wanted, Boolean closeStart, int width, int height,
                                  double minDistance, Random random) {
        List<Point> candidates = new ArrayList<>();
        for (double x = EDGE_PARSECS; x < width - EDGE_PARSECS; x += HOME_CANDIDATE_STEP) {
            for (double y = EDGE_PARSECS; y < labelFloor(height); y += HOME_CANDIDATE_STEP) {
                candidates.add(new Point(round(x, width), round(y, height)));
            }
        }
        List<Point> stars = new ArrayList<>(List.of(special));
        List<Home> homes = new ArrayList<>();
        while (homes.size() < wanted) {
            List<Point> order = new ArrayList<>(candidates);
            if (homes.isEmpty()) {
                Collections.shuffle(order, random);
            } else {
                Map<Point, Double> nearest = new HashMap<>();
                for (Point point : order) {
                    nearest.put(point, homes.stream()
                            .mapToDouble(home -> distance(home.point(), point)).min().orElse(0));
                }
                if (closeStart) {
                    order.removeIf(point -> nearest.get(point) < CLOSE_START_MIN_PARSECS);
                    order.sort(Comparator.comparingDouble(nearest::get));
                } else {
                    order.sort(Comparator.comparingDouble((Point point) -> -nearest.get(point)));
                }
            }
            Home home = null;
            for (Point point : order) {
                home = fitRing(point, homes, stars, width, height, minDistance,
                        HomeNeighbourhood.clearParsecs(closeStart), random);
                if (home != null) {
                    break;
                }
            }
            if (home == null) {
                return homes;
            }
            homes.add(home);
            stars.add(home.point());
            stars.addAll(home.ring());
        }
        return homes;
    }

    /**
     * Узор вокруг точки — {@link HomeNeighbourhood}: случайный поворот и отражение, пока не встанет.
     * Встал — значит, все звёзды узора на поле, ни одна не ближе законного к уже поставленным, и
     * пустая округа не нарушена ни у новой родной звезды, ни у прежних.
     */
    private Home fitRing(Point home, List<Home> homes, List<Point> stars, int width, int height,
                         double minDistance, double clear, Random random) {
        for (Point star : stars) {
            if (distance(star, home) < clear) {
                return null;
            }
        }
        for (int turn = 0; turn < ROTATIONS; turn++) {
            double rotation = random.nextDouble() * 360;
            boolean mirrored = random.nextBoolean();
            List<Point> ring = new ArrayList<>(HomeNeighbourhood.RING.size());
            for (HomeNeighbourhood.Star star : HomeNeighbourhood.RING) {
                double angle = Math.toRadians(rotation + (mirrored ? -star.degrees() : star.degrees()));
                double x = home.x() + star.parsecs() * Math.cos(angle);
                double y = home.y() + star.parsecs() * Math.sin(angle);
                if (x < EDGE_PARSECS || x > width - EDGE_PARSECS || y < EDGE_PARSECS || y > labelFloor(height)) {
                    ring = null;
                    break;
                }
                ring.add(new Point(round(x, width), round(y, height)));
            }
            if (ring != null && ringFits(ring, homes, stars, minDistance, clear)) {
                return new Home(home, ring);
            }
        }
        return null;
    }

    private boolean ringFits(List<Point> ring, List<Home> homes, List<Point> stars, double minDistance,
                             double clear) {
        for (Point star : ring) {
            for (Home other : homes) {
                if (distance(other.point(), star) < clear) {
                    return false;
                }
            }
            for (Point other : stars) {
                if (distance(other, star) < minDistance) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Остальные звёзды — бросками в случайные точки: вне пустой округи родных звёзд, на поле и не
     * ближе промежутка к поставленным. Промежуток сперва широкий и сужается, только если места не
     * хватило ({@link #FILL_SPACINGS}).
     */
    private void fill(List<Point> points, List<Point> homes, int starCount, int width, int height,
                      double minDistance, double clear, Random random) {
        List<Double> spacings = new ArrayList<>();
        for (double spacing : FILL_SPACINGS) {
            if (spacing > minDistance) {
                spacings.add(spacing);
            }
        }
        spacings.add(minDistance);
        for (double spacing : spacings) {
            int throwsLeft = FILL_THROWS_PER_STAR * Math.max(1, starCount - points.size());
            while (points.size() < starCount && throwsLeft-- > 0) {
                Point point = new Point(
                        round(EDGE_PARSECS + random.nextDouble() * (width - 2 * EDGE_PARSECS), width),
                        round(EDGE_PARSECS + random.nextDouble() * (labelFloor(height) - EDGE_PARSECS), height));
                if (free(point, points, homes, spacing, clear)) {
                    points.add(point);
                }
            }
        }
    }

    private boolean free(Point point, List<Point> points, List<Point> homes, double spacing, double clear) {
        for (Point home : homes) {
            if (distance(home, point) < clear) {
                return false;
            }
        }
        for (Point other : points) {
            if (distance(other, point) < spacing) {
                return false;
            }
        }
        return true;
    }

    /** Нижняя граница звёзд: под нижним рядом остаётся кромка под подписи (п. 11.3). */
    private static double labelFloor(int height) {
        return height * (1 - BOTTOM_LABEL_ROOM);
    }

    static double distance(Point a, Point b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    /** Округляет до шага сетки и не выпускает звезду за край поля. */
    private Double round(double value, Integer bound) {
        double stepped = Math.round(value / COORDINATE_STEP) * COORDINATE_STEP;
        double clamped = Math.min(Math.max(stepped, 0), bound - COORDINATE_STEP);
        return Math.round(clamped * 10.0) / 10.0;
    }

    /** Точка карты в парсеках — с шагом в десятую долю (см. {@link #COORDINATE_STEP}). */
    public record Point(Double x, Double y) {
    }
}
