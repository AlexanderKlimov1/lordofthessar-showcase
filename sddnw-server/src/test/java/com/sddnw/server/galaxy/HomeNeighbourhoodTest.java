package com.sddnw.server.galaxy;

import com.sddnw.server.config.GameProperties;
import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.enums.GalaxySize;
import com.sddnw.server.service.FlightRules;
import com.sddnw.server.service.PopulationCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Окрестность родного мира — 19.10.2026, требование хозяина проекта: разведчик со стартовым
 * топливом долетает до одной соседней звезды, с баками — до ещё одной, второй круг открывает
 * следующая технология топлива, а с ней и баками — дальние звёзды второго круга; и у всех империй
 * это одно и то же. Проверяется на каждом размере галактики, при пределе империй, на двух десятках
 * зёрен, обычным и тесным стартом — дальностями самих правил полёта, а не числами наизусть.
 */
class HomeNeighbourhoodTest {

    private final GalaxyGenerator generator = new GalaxyGenerator(
            new GameProperties(8, 4, 1.5, "star-names.txt", null, null, null, null, null), null, null, new PopulationCalculator());
    private final FlightRules flight = new FlightRules();

    private GameEntity game(GalaxySize size, long seed, boolean closeStart) {
        GameEntity game = new GameEntity();
        game.setWidthParsecs(size.getWidthParsecs());
        game.setHeightParsecs(size.getHeightParsecs());
        game.setStarCount(size.getStarCount());
        game.setGalaxySize(size);
        game.setSeed(seed);
        game.setCloseStart(closeStart);
        return game;
    }

    private long within(List<GalaxyGenerator.Point> points, GalaxyGenerator.Point home, double range) {
        return points.stream()
                .filter(point -> point != home && GalaxyGenerator.distance(point, home) <= range)
                .count();
    }

    @Test
    @DisplayName("Звёзд 40, 60, 80 и 100 вместе с особой; империй — сколько помещается")
    void starCounts() {
        assertThat(GalaxySize.SMALL.getTotalStarCount()).isEqualTo(40);
        assertThat(GalaxySize.MEDIUM.getTotalStarCount()).isEqualTo(60);
        assertThat(GalaxySize.LARGE.getTotalStarCount()).isEqualTo(80);
        assertThat(GalaxySize.HUGE.getTotalStarCount()).isEqualTo(100);
        for (GalaxySize size : GalaxySize.values()) {
            assertThat(size.getMaxEmpires() * HomeNeighbourhood.starsPerEmpire())
                    .as("узоры %s помещаются в число звёзд", size)
                    .isLessThan(size.getTotalStarCount());
        }
    }

    @Test
    @DisplayName("У каждого дома: 1 звезда на стартовом топливе, 2 с баками, 4 с дейтерием, 6 с ним и баками")
    void everyHomeHasTheSameRings() {
        int start = flight.rangeParsecs(Set.of(), 0);
        int tanks = flight.rangeParsecs(Set.of(), 50);
        int next = flight.rangeParsecs(Set.of("deuterium-fuel-cells"), 0);
        int nextTanks = flight.rangeParsecs(Set.of("deuterium-fuel-cells"), 50);
        for (GalaxySize size : GalaxySize.values()) {
            for (boolean close : new boolean[]{false, true}) {
                for (long seed = 1; seed <= 20; seed++) {
                    GameEntity game = game(size, seed, close);
                    GalaxyGenerator.Layout layout = generator.placeStars(game, size.getMaxEmpires(), close,
                            new Random(seed));
                    String where = size + (close ? " тесный" : "") + " зерно " + seed;
                    assertThat(layout.homes()).as(where).isEqualTo(size.getMaxEmpires());
                    assertThat(layout.points()).as(where).hasSize(size.getTotalStarCount());

                    List<GalaxyGenerator.Point> points = layout.points();
                    for (int slot = 1; slot <= layout.homes(); slot++) {
                        GalaxyGenerator.Point home = points.get(slot);
                        assertThat(within(points, home, start)).as(where + " стартовое топливо").isEqualTo(1);
                        if (close) {
                            // Тесный старт (гостевая партия): пустая округа узкая — сразу за стартовым
                            // топливом, а дальше чужие звёзды стоят вперемешку с узором.
                            assertThat(within(points, home, HomeNeighbourhood.CLOSE_CLEAR_PARSECS - 0.01))
                                    .as(where + " узкая округа").isEqualTo(1);
                            assertThat(within(points, home, nextTanks)).as(where + " дейтерий с баками")
                                    .isGreaterThanOrEqualTo(6);
                            continue;
                        }
                        assertThat(within(points, home, tanks)).as(where + " с баками").isEqualTo(2);
                        assertThat(within(points, home, next)).as(where + " дейтерий").isEqualTo(4);
                        assertThat(within(points, home, HomeNeighbourhood.CLEAR_PARSECS - 0.01)).as(where).isEqualTo(4);
                        assertThat(within(points, home, nextTanks)).as(where + " дейтерий с баками")
                                .isGreaterThanOrEqualTo(6);
                        for (GalaxyGenerator.Point point : points) {
                            assertThat(point.x()).isBetween(0.0, (double) size.getWidthParsecs());
                            assertThat(point.y()).isBetween(0.0, (double) size.getHeightParsecs());
                        }
                    }
                    // Звёзды не ближе законного друг к другу.
                    for (int i = 0; i < points.size(); i++) {
                        for (int j = i + 1; j < points.size(); j++) {
                            assertThat(GalaxyGenerator.distance(points.get(i), points.get(j)))
                                    .as(where).isGreaterThanOrEqualTo(1.5);
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("Огромная галактика: восемь стартов разнесены — две ближайшие родные звезды не ближе 13 пк (было 12,7 — стало 17)")
    void hugeHomesAreSpread() {
        double worst = Double.MAX_VALUE;
        for (long seed = 1; seed <= 20; seed++) {
            GalaxyGenerator.Layout layout = generator.placeStars(game(GalaxySize.HUGE, seed, false), 8, false,
                    new Random(seed));
            List<GalaxyGenerator.Point> homes = layout.points().subList(1, 9);
            double closest = Double.MAX_VALUE;
            for (int i = 0; i < homes.size(); i++) {
                for (int j = i + 1; j < homes.size(); j++) {
                    closest = Math.min(closest, GalaxyGenerator.distance(homes.get(i), homes.get(j)));
                }
            }
            worst = Math.min(worst, closest);
        }
        assertThat(worst).isGreaterThanOrEqualTo(13.0);
    }

    @Test
    @DisplayName("Тот же жребий — та же галактика")
    void repeatable() {
        GameEntity game = game(GalaxySize.HUGE, 77, false);
        assertThat(generator.placeStars(game, 8, false, new Random(77)).points())
                .isEqualTo(generator.placeStars(game, 8, false, new Random(77)).points());
    }
}
