package com.sddnw.server.service;

import com.sddnw.server.dto.VisitorDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Человек или бот — backlog-promo, пункт 63.
 * <p>
 * Проверяется то, ради чего правило заведено: робот по строке браузера — бот, даже если он «дочитал» страницу
 * скриптом; человек с телефоном Cubot или в Яндекс Браузере — не робот; открывший и ушедший — неясно, а не человек.
 */
class VisitorRulesTest {

    private static final OffsetDateTime T0 = OffsetDateTime.of(2026, 10, 25, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/130.0.0.0 Safari/537.36";
    private static final String IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";
    private static final String YANDEX = "Mozilla/5.0 (Linux; Android 13; SM-A536B) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0.0.0 YaBrowser/24.4.1.99.00 SA/3 Mobile Safari/537.36";
    private static final String CUBOT = "Mozilla/5.0 (Linux; Android 12; CUBOT X50 Build/SP1A) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36";
    private static final String GOOGLEBOT = "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)";
    private static final String TELEGRAM = "TelegramBot (like TwitterBot)";
    private static final String HEADLESS = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "HeadlessChrome/130.0.0.0 Safari/537.36";

    private static VisitorRules.Step step(String visitor, String step, String detail, Integer turn, int minute) {
        return new VisitorRules.Step(visitor, null, step, detail, turn, T0.plusMinutes(minute));
    }

    private static VisitorDto only(List<VisitorRules.Step> steps, String userAgent) {
        return VisitorRules.visitors(steps, userAgent == null ? Map.of() : Map.of("v", userAgent)).get(0);
    }

    @Test
    @DisplayName("Короткое имя браузера: Chrome · Windows, Safari · iOS, Яндекс Браузер · Android, имя робота")
    void labels() {
        assertEquals("Chrome 130 · Windows", VisitorRules.label(CHROME));
        assertEquals("Safari 17 · iOS", VisitorRules.label(IPHONE));
        assertEquals("Yandex Browser 24 · Android", VisitorRules.label(YANDEX));
        assertEquals("Googlebot", VisitorRules.label(GOOGLEBOT));
        assertEquals("TelegramBot", VisitorRules.label(TELEGRAM));
    }

    @Test
    @DisplayName("Роботы по строке браузера — боты; Яндекс Браузер и телефон Cubot — нет")
    void botAgents() {
        assertTrue(VisitorRules.botAgent(GOOGLEBOT));
        assertTrue(VisitorRules.botAgent(TELEGRAM));
        assertTrue(VisitorRules.botAgent(HEADLESS));
        assertTrue(VisitorRules.botAgent("curl/8.4.0"));
        assertTrue(VisitorRules.botAgent(""));
        assertFalse(VisitorRules.botAgent(CHROME));
        assertFalse(VisitorRules.botAgent(YANDEX));
        assertFalse(VisitorRules.botAgent(CUBOT));
    }

    @Test
    @DisplayName("Строка робота важнее поведения: «дочитавший» Googlebot — всё равно бот")
    void botAgentBeatsBehaviour() {
        VisitorDto visitor = only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                step("v", "blog.read", "post:manifest", null, 1),
                step("v", "blog.time", "post:manifest,sec:60", null, 2)), GOOGLEBOT);
        assertEquals(VisitorRules.BOT, visitor.verdict());
        assertEquals(List.of("ua-bot"), visitor.reasons());
        assertEquals("Googlebot", visitor.browser());
    }

    @Test
    @DisplayName("Браузер, которым управляет программа, и запрос без строки браузера — боты")
    void webdriverAndEmptyAgent() {
        assertEquals(List.of("webdriver"), only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                step("v", "env.webdriver", "post:manifest", null, 0)), CHROME).reasons());
        assertEquals(List.of("ua-empty"), only(List.of(step("v", "screen.auth", null, null, 0)), "").reasons());
        assertEquals(List.of("ua-headless"), only(List.of(step("v", "blog.view", null, null, 0)), HEADLESS).reasons());
    }

    @Test
    @DisplayName("Человек: ход в партии, вход в игру, живой ввод, «Играть» или дочитал, пробыв не меньше 10 секунд")
    void humanSignals() {
        assertEquals(List.of("turn", "entered"), only(List.of(
                step("v", "screen.auth", null, null, 0),
                step("v", "entry.guest", null, null, 1),
                step("v", "game.turn", null, 3, 5)), CHROME).reasons());
        assertEquals(List.of("input"), only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                step("v", "human.input", "post:manifest", null, 0)), IPHONE).reasons());
        assertEquals(List.of("read"), only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                step("v", "blog.read", "post:manifest", null, 1),
                step("v", "blog.time", "post:manifest,sec:45", null, 1)), CHROME).reasons());
    }

    @Test
    @DisplayName("Открыл и ушёл — неясно; «дочитал» за три секунды — тоже неясно, а не человек")
    void unclear() {
        assertEquals(VisitorRules.UNCLEAR, only(List.of(step("v", "blog.view", "post:manifest", null, 0)), CHROME).verdict());
        assertEquals(VisitorRules.UNCLEAR, only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                step("v", "blog.read", "post:manifest", null, 0),
                step("v", "blog.time", "post:manifest,sec:3", null, 0)), CHROME).verdict());
    }

    @Test
    @DisplayName("Строку браузера не записывали (посетитель до выкладки) — не бот, а по поведению")
    void unknownAgentIsNotBot() {
        assertEquals(VisitorRules.UNCLEAR, only(List.of(step("v", "screen.auth", null, null, 0)), null).verdict());
        assertEquals(VisitorRules.HUMAN, only(List.of(
                step("v", "entry.guest", null, null, 0),
                step("v", "game.turn", null, 2, 3)), null).verdict());
    }

    @Test
    @DisplayName("Браузер администратора или модератора — «свой», что бы он ни делал")
    void staff() {
        VisitorDto visitor = only(List.of(
                step("v", "blog.view", "post:manifest", null, 0),
                new VisitorRules.Step("v", "ADMIN", "screen.menu", null, null, T0.plusMinutes(1))), CHROME);
        assertEquals(VisitorRules.STAFF, visitor.verdict());
    }

    @Test
    @DisplayName("Путь посетителя: записи, откуда пришёл, до какого хода дошёл, где ушёл")
    void pathFacts() {
        VisitorDto visitor = only(List.of(
                step("v", "blog.view", "post:storage,ref:reddit.com,src:reddit,dev:phone,lang:en,tz:Europe-Berlin", null, 0),
                step("v", "blog.view", "post:index", null, 1),
                step("v", "blog.play", "post:index", null, 2),
                step("v", "game.turn", null, 4, 9),
                step("v", "screen.menu", null, null, 12)), IPHONE);
        assertEquals(List.of("storage", "index"), visitor.posts());
        assertEquals("reddit.com", visitor.referrer());
        assertEquals("Europe-Berlin", visitor.timeZone());
        assertEquals(4, visitor.maxTurn());
        assertEquals("screen.menu", visitor.lastStep());
        assertEquals(5, visitor.steps());
    }
}
