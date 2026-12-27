package com.sddnw.server.service;

import com.sddnw.server.dto.BlogStatsDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Сводка посетителей блога — backlog-promo, пункт 62.
 * <p>
 * Проверяется то, ради чего сводка заведена: свои визиты хозяина не заслоняют чужих читателей, «дошёл до игры» —
 * только ход в партии ПОСЛЕ блога, а забытая открытой вкладка не превращает пять секунд чтения в час.
 */
class BlogStatsTest {

    private static final OffsetDateTime T0 = OffsetDateTime.of(2026, 10, 23, 10, 0, 0, 0, ZoneOffset.UTC);

    private static BlogStats.Step step(String visitor, String step, String detail, int minute) {
        return new BlogStats.Step(visitor, null, step, detail, T0.plusMinutes(minute));
    }

    @Test
    @DisplayName("Просмотры, читатели, нажавшие «Играть» и дошедшие до хода — по записям и всего")
    void countsFunnelOfReaders() {
        List<BlogStats.Step> steps = List.of(
                step("reader-one", "blog.view", "post:manifest,ref:reddit.com,src:reddit,dev:pc,lang:en,tz:Europe-Berlin", 0),
                step("reader-one", "blog.read", "post:manifest", 3),
                step("reader-one", "blog.play", "post:manifest", 4),
                step("reader-one", "game.turn", null, 9),
                step("reader-two", "blog.view", "post:manifest,dev:phone,lang:ru,tz:Europe-Moscow", 1),
                step("reader-two", "blog.time", "post:manifest,sec:40", 2),
                step("reader-two", "blog.view", "post:index,dev:phone,lang:ru,tz:Europe-Moscow", 5));
        BlogStatsDto stats = BlogStats.summarize(steps, 7);
        assertEquals(3, stats.views());
        assertEquals(2, stats.visitors());
        assertEquals(1, stats.readers());
        assertEquals(1, stats.playClicks());
        assertEquals(1, stats.players());
        BlogStatsDto.Post manifest = stats.posts().get(0);
        assertEquals("manifest", manifest.post());
        assertEquals(2, manifest.views());
        assertEquals(1, manifest.players());
        assertEquals(40, manifest.medianSeconds());
        assertEquals(new BlogStatsDto.Share("direct", 1), stats.referrers().get(0));
        assertEquals(2, stats.referrers().size());
        assertEquals(List.of(new BlogStatsDto.Share("reddit", 1)), stats.sources());
    }

    @Test
    @DisplayName("Браузер, где входил администратор или модератор, в сводку не идёт")
    void staffIsExcluded() {
        List<BlogStats.Step> steps = List.of(
                step("owner-browser", "blog.view", "post:manifest", 0),
                new BlogStats.Step("owner-browser", "ADMIN", "screen.menu", null, T0.plusMinutes(1)),
                step("stranger", "blog.view", "post:manifest", 2));
        BlogStatsDto stats = BlogStats.summarize(steps, 7);
        assertEquals(1, stats.visitors());
        assertEquals(1, stats.views());
        assertEquals(1, stats.staffExcluded());
    }

    @Test
    @DisplayName("Ход в партии ДО первого просмотра блога в «дошёл до игры» не считается")
    void turnBeforeBlogIsNotConversion() {
        List<BlogStats.Step> steps = List.of(
                step("old-player", "game.turn", null, 0),
                step("old-player", "blog.view", "post:manifest", 5));
        assertEquals(0, BlogStats.summarize(steps, 7).players());
    }

    @Test
    @DisplayName("Время на странице: медиана, а забытая вкладка больше часа не учитывается")
    void medianIgnoresForgottenTabs() {
        List<BlogStats.Step> steps = List.of(
                step("a", "blog.view", "post:manifest", 0),
                step("a", "blog.time", "post:manifest,sec:30", 1),
                step("b", "blog.view", "post:manifest", 0),
                step("b", "blog.time", "post:manifest,sec:90", 1),
                step("c", "blog.view", "post:manifest", 0),
                step("c", "blog.time", "post:manifest,sec:86400", 1));
        assertEquals(60, BlogStats.summarize(steps, 7).medianSeconds());
        assertNull(BlogStats.median(List.of()));
    }
}
