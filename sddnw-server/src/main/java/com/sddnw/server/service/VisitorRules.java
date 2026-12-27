package com.sddnw.server.service;

import com.sddnw.server.dto.VisitorDto;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Человек или бот — backlog-promo, пункт 63 (25.10.2026, решение хозяина проекта): по строке браузера и пути
 * посетителя. Разбор воронки — только по людям (правило хозяина: настоящий игрок — сделавший ход, прочее скорее
 * боты), а сводка «Visitors» без этого правила мерила роботов вместе с читателями.
 * <p>
 * Порядок решения:
 * <ol>
 *   <li><b>свой</b> ({@code STAFF}) — в браузере входил администратор или модератор;</li>
 *   <li><b>бот</b> — нет строки браузера, строка не браузерная ({@code curl}, {@code python-requests}) или называет
 *       робота ({@code Googlebot}, {@code TelegramBot}, {@code HeadlessChrome}), либо браузер сам сказал, что им
 *       управляет программа ({@code navigator.webdriver}). Строка браузера важнее поведения: робот, открывший страницу
 *       скриптом, иначе выглядел бы человеком, зашедшим и ушедшим;</li>
 *   <li><b>человек</b> — сделал ход в партии, вошёл в игру, был живой ввод (мышь, касание, клавиши), нажал «Играть» в
 *       блоге или дочитал запись, пробыв на ней не меньше {@link #READ_SECONDS} секунд;</li>
 *   <li>иначе <b>неясно</b> — открыл и ушёл: так ведут себя и роботы с настоящей строкой браузера, и люди.</li>
 * </ol>
 * Чистое правило без базы — ради юнит-теста; шаги и строки браузеров подаёт {@link FunnelService}.
 */
final class VisitorRules {

    static final String HUMAN = "HUMAN";
    static final String BOT = "BOT";
    static final String UNCLEAR = "UNCLEAR";
    static final String STAFF = "STAFF";

    /** Дочитать запись быстрее не успевает и тот, кто пролистал её глазами. */
    static final int READ_SECONDS = 10;

    /**
     * Слова, которыми называют себя роботы, проверщики ссылок и автоматы. Не «yandex» целиком: Яндекс Браузер — человек
     * ({@code YaBrowser}), а роботы Яндекса и так называют себя {@code YandexBot}.
     */
    private static final Pattern BOT_WORDS = Pattern.compile(
            // «(?<!cu)» — телефоны Cubot называют себя в строке браузера, и человек с таким телефоном не робот.
            "(?<!cu)bot\\b|(?<!cu)bot/|crawl|spider|slurp|preview|externalhit|fetcher|http-?client|python|curl|wget|go-http|java/"
                    + "|okhttp|axios|scrapy|lighthouse|pagespeed|headless|phantom|selenium|puppeteer|playwright"
                    + "|whatsapp|telegram|discord|skype|vkshare|ahrefs|semrush|mj12|petal|bytespider|gptbot|claude"
                    + "|ccbot|amazonbot|applebot|duckduck|baidu|uptime|monitor|check|scan",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BOT_NAME = Pattern.compile(
            "([A-Za-z][\\w.-]*(?:bot|spider|crawler|preview|externalhit|fetcher|headlesschrome)[\\w.-]*)",
            Pattern.CASE_INSENSITIVE);

    private VisitorRules() {
    }

    /** Шаг воронки, нужный правилу. */
    record Step(String visitor, String role, String step, String detail, Integer turn, OffsetDateTime at) {
    }

    /** Приговор и почему. */
    record Verdict(String verdict, List<String> reasons) {
    }

    /** Строка браузера называет робота или не браузерная вовсе. */
    static boolean botAgent(String userAgent) {
        return userAgent == null || userAgent.isBlank() || !userAgent.startsWith("Mozilla/")
                || BOT_WORDS.matcher(userAgent).find();
    }

    /**
     * Короткое имя: {@code Chrome 130 · Windows}, {@code Safari 17 · iOS}, {@code Yandex Browser 24 · Android}; у
     * робота — его имя из строки ({@code Googlebot}). Без строки — пусто.
     */
    static String label(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return null;
        }
        if (botAgent(userAgent)) {
            Matcher name = BOT_NAME.matcher(userAgent);
            if (name.find()) {
                return name.group(1);
            }
            int end = userAgent.indexOf(' ');
            return end > 0 ? userAgent.substring(0, end) : userAgent;
        }
        String browser = version(userAgent, "Edg/", "Edge");
        browser = browser != null ? browser : version(userAgent, "OPR/", "Opera");
        browser = browser != null ? browser : version(userAgent, "YaBrowser/", "Yandex Browser");
        browser = browser != null ? browser : version(userAgent, "Firefox/", "Firefox");
        browser = browser != null ? browser : version(userAgent, "Chrome/", "Chrome");
        browser = browser != null ? browser : version(userAgent, "CriOS/", "Chrome");
        browser = browser != null ? browser
                : userAgent.contains("Safari/") ? (version(userAgent, "Version/", "Safari") != null
                        ? version(userAgent, "Version/", "Safari") : "Safari") : "?";
        String system = userAgent.contains("Windows") ? "Windows"
                : userAgent.contains("Android") ? "Android"
                : userAgent.contains("iPhone") || userAgent.contains("iPad") ? "iOS"
                : userAgent.contains("Mac OS X") ? "macOS"
                : userAgent.contains("Linux") ? "Linux" : "?";
        return browser + " · " + system;
    }

    private static String version(String userAgent, String marker, String name) {
        int at = userAgent.indexOf(marker);
        if (at < 0) {
            return null;
        }
        int start = at + marker.length();
        int end = start;
        while (end < userAgent.length() && Character.isDigit(userAgent.charAt(end))) {
            end++;
        }
        return end > start ? name + " " + userAgent.substring(start, end) : name;
    }

    /**
     * Посетители за срок — свежие первыми.
     *
     * @param steps      шаги воронки за срок, по времени
     * @param userAgents строка браузера посетителя: нет ключа — строку не записывали (пришёл до миграции 163),
     *                   пустая — запрос пришёл без неё
     */
    static List<VisitorDto> visitors(List<Step> steps, Map<String, String> userAgents) {
        Map<String, Tally> tallies = new LinkedHashMap<>();
        for (Step step : steps) {
            tallies.computeIfAbsent(step.visitor(), key -> new Tally(step.at())).add(step);
        }
        List<VisitorDto> rows = new ArrayList<>();
        tallies.forEach((visitor, tally) -> {
            String userAgent = userAgents.get(visitor);
            Verdict verdict = judge(tally, userAgent);
            rows.add(new VisitorDto(visitor, verdict.verdict(), verdict.reasons(), label(userAgent),
                    userAgent == null || userAgent.isBlank() ? null : userAgent,
                    tally.first, tally.last, tally.steps, tally.blogViews, List.copyOf(tally.posts), tally.read,
                    tally.maxSeconds == 0 ? null : tally.maxSeconds, tally.played, tally.maxTurn, tally.entered,
                    tally.input, tally.webdriver, tally.role, tally.view.get("ref"), tally.view.get("src"),
                    tally.view.get("dev"), tally.view.get("lang"), tally.view.get("tz"), tally.lastStep, tally.siteViews));
        });
        rows.sort(Comparator.comparing(VisitorDto::lastSeen).reversed());
        return rows;
    }

    /** Приговор по накопленному пути и строке браузера — см. порядок в описании класса. */
    static Verdict judge(Tally tally, String userAgent) {
        if (tally.staff) {
            return new Verdict(STAFF, List.of("staff"));
        }
        List<String> bot = new ArrayList<>();
        // null — строку не записывали (посетитель пришёл до миграции 163): признак неизвестен, а не «бот»;
        // пустая строка — запрос пришёл без неё, так ходят простые роботы.
        if (userAgent == null) {
            // строку не судим
        } else if (userAgent.isBlank()) {
            bot.add("ua-empty");
        } else if (botAgent(userAgent)) {
            bot.add(userAgent.toLowerCase().contains("headless") ? "ua-headless" : "ua-bot");
        }
        if (tally.webdriver) {
            bot.add("webdriver");
        }
        if (!bot.isEmpty()) {
            return new Verdict(BOT, bot);
        }
        List<String> human = new ArrayList<>();
        if (tally.maxTurn != null) {
            human.add("turn");
        }
        if (tally.entered) {
            human.add("entered");
        }
        if (tally.input) {
            human.add("input");
        }
        if (tally.played) {
            human.add("play");
        }
        if (tally.read && tally.maxSeconds >= READ_SECONDS) {
            human.add("read");
        }
        return human.isEmpty() ? new Verdict(UNCLEAR, List.of("no-signals")) : new Verdict(HUMAN, human);
    }

    /** Путь одного посетителя, свёрнутый в признаки. */
    static final class Tally {
        final OffsetDateTime first;
        OffsetDateTime last;
        int steps;
        int blogViews;
        /** Заходов на главную страницу домена (26.10.2026). */
        int siteViews;
        final Set<String> posts = new LinkedHashSet<>();
        boolean read;
        int maxSeconds;
        boolean played;
        Integer maxTurn;
        boolean entered;
        boolean input;
        boolean webdriver;
        boolean staff;
        String role;
        String lastStep;
        Map<String, String> view = Map.of();

        Tally(OffsetDateTime first) {
            this.first = first;
            this.last = first;
        }

        void add(Step step) {
            steps++;
            last = step.at();
            lastStep = step.step();
            if (step.role() != null) {
                role = step.role();
                staff |= "ADMIN".equals(step.role()) || "MODERATOR".equals(step.role());
            }
            Map<String, String> detail = BlogStats.parse(step.detail());
            switch (step.step()) {
                case "blog.view" -> {
                    blogViews++;
                    posts.add(detail.getOrDefault("post", "index"));
                    if (view.isEmpty()) {
                        view = detail;
                    }
                }
                // Заход на главную страницу (26.10.2026) несёт те же признаки, что и просмотр блога: откуда, метка,
                // устройство, язык, пояс. Берутся первые за срок — у кого блога не было, они только отсюда.
                case "site.view" -> {
                    siteViews++;
                    if (view.isEmpty()) {
                        view = detail;
                    }
                }
                case "blog.read" -> read = true;
                case "blog.play" -> played = true;
                case "blog.time" -> {
                    try {
                        int sec = Integer.parseInt(detail.getOrDefault("sec", "0"));
                        if (sec <= BlogStats.MAX_SECONDS) {
                            maxSeconds = Math.max(maxSeconds, sec);
                        }
                    } catch (NumberFormatException ignored) {
                        // чужой мусор в подробности — просто без времени
                    }
                }
                case "game.turn" -> maxTurn = Math.max(maxTurn == null ? 0 : maxTurn, step.turn() == null ? 0 : step.turn());
                case "human.input" -> input = true;
                case "env.webdriver" -> webdriver = true;
                default -> {
                    if (step.step().startsWith("entry.")) {
                        entered = true;
                    }
                }
            }
        }
    }
}
