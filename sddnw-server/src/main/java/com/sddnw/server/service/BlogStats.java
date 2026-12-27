package com.sddnw.server.service;

import com.sddnw.server.dto.BlogStatsDto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Сводка посетителей блога из шагов воронки — раздел «Visitors» (backlog-promo, пункт 62).
 * <p>
 * Страницы блога пишут шаги в ту же воронку, что и игра, под тем же случайным номером браузера
 * ({@code sddnw-client/scripts/build-blog.mjs}):
 * <ul>
 *   <li>{@code blog.view} — открыл страницу: {@code post:<имя>,ref:<сайт>,src:<utm_source>,dev:<pc|phone|tablet>,
 *       lang:<язык>,tz:<часовой пояс>};</li>
 *   <li>{@code blog.read} — долистал запись до конца: {@code post:<имя>};</li>
 *   <li>{@code blog.play} — нажал «Играть»: {@code post:<имя>};</li>
 *   <li>{@code blog.time} — ушёл со страницы: {@code post:<имя>,sec:<секунд>}.</li>
 * </ul>
 * «Дошёл до игры» — шаг {@code game.turn} того же браузера после первого просмотра блога: по правилу хозяина
 * проекта настоящий игрок — тот, кто сделал ход, прочее — скорее боты. Браузеры, где хоть раз входил администратор
 * или модератор, в сводку не идут: иначе свои проверки хозяина заслоняют чужих читателей.
 * <p>
 * Чистое правило без базы — ради юнит-теста; выборку делает {@link FunnelService#blogStats}.
 */
final class BlogStats {

    /** Шаг воронки, нужный сводке. */
    record Step(String visitor, String role, String step, String detail, OffsetDateTime at) {
    }

    /** Время на странице больше часа — вкладка, забытая открытой, а не чтение. */
    static final int MAX_SECONDS = 3600;

    private static final String DIRECT = "direct";

    private BlogStats() {
    }

    static BlogStatsDto summarize(List<Step> all, int days) {
        return summarize(all, days, Set.of(), List.of());
    }

    /**
     * @param drop     кого ещё не считать — ботов или «неясных» по фильтру раздела (backlog-promo, пункт 63)
     * @param verdicts сколько посетителей за срок оказалось людьми, ботами, неясными и своими — строкой над сводкой
     */
    static BlogStatsDto summarize(List<Step> all, int days, Set<String> drop, List<BlogStatsDto.Share> verdicts) {
        Set<String> staff = new HashSet<>();
        for (Step step : all) {
            if ("ADMIN".equals(step.role()) || "MODERATOR".equals(step.role())) {
                staff.add(step.visitor());
            }
        }
        List<Step> steps = all.stream()
                .filter(step -> !staff.contains(step.visitor()) && !drop.contains(step.visitor())).toList();

        Map<String, OffsetDateTime> firstView = new HashMap<>();
        Map<String, Map<String, String>> firstViewDetail = new HashMap<>();
        Map<String, OffsetDateTime> lastTurn = new HashMap<>();
        for (Step step : steps) {
            if ("blog.view".equals(step.step()) && !firstView.containsKey(step.visitor())) {
                firstView.put(step.visitor(), step.at());
                firstViewDetail.put(step.visitor(), parse(step.detail()));
            }
            if ("game.turn".equals(step.step())) {
                lastTurn.merge(step.visitor(), step.at(), (a, b) -> a.isAfter(b) ? a : b);
            }
        }
        Set<String> players = new HashSet<>();
        firstView.forEach((visitor, at) -> {
            OffsetDateTime turn = lastTurn.get(visitor);
            if (turn != null && !turn.isBefore(at)) {
                players.add(visitor);
            }
        });

        int views = 0;
        Set<String> readers = new HashSet<>();
        Set<String> clickers = new HashSet<>();
        List<Integer> seconds = new ArrayList<>();
        Map<LocalDate, int[]> dayViews = new TreeMap<>();
        Map<LocalDate, Set<String>> dayVisitors = new HashMap<>();
        Map<String, PostTally> posts = new LinkedHashMap<>();
        for (Step step : steps) {
            if (!step.step().startsWith("blog.")) {
                continue;
            }
            Map<String, String> detail = parse(step.detail());
            String post = detail.getOrDefault("post", "index");
            PostTally tally = posts.computeIfAbsent(post, key -> new PostTally());
            switch (step.step()) {
                case "blog.view" -> {
                    views++;
                    tally.views++;
                    tally.visitors.add(step.visitor());
                    LocalDate day = step.at().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
                    dayViews.computeIfAbsent(day, key -> new int[1])[0]++;
                    dayVisitors.computeIfAbsent(day, key -> new HashSet<>()).add(step.visitor());
                }
                case "blog.read" -> {
                    readers.add(step.visitor());
                    tally.readers.add(step.visitor());
                }
                case "blog.play" -> {
                    clickers.add(step.visitor());
                    tally.clickers.add(step.visitor());
                }
                case "blog.time" -> {
                    Integer sec = seconds(detail.get("sec"));
                    if (sec != null) {
                        seconds.add(sec);
                        tally.seconds.add(sec);
                    }
                }
                default -> {
                }
            }
        }

        List<BlogStatsDto.Day> daily = new ArrayList<>();
        dayViews.forEach((day, count) -> daily.add(new BlogStatsDto.Day(day, count[0], dayVisitors.get(day).size())));
        List<BlogStatsDto.Post> postRows = posts.entrySet().stream()
                .filter(entry -> entry.getValue().views > 0)
                .map(entry -> {
                    PostTally tally = entry.getValue();
                    int played = (int) tally.visitors.stream().filter(players::contains).count();
                    return new BlogStatsDto.Post(entry.getKey(), tally.views, tally.visitors.size(),
                            tally.readers.size(), tally.clickers.size(), played, median(tally.seconds));
                })
                .sorted(Comparator.comparing(BlogStatsDto.Post::views).reversed()
                        .thenComparing(BlogStatsDto.Post::post))
                .toList();

        return new BlogStatsDto(days, views, firstView.size(), readers.size(), clickers.size(), players.size(),
                median(seconds), staff.size(), daily, postRows,
                shares(firstViewDetail, "ref", DIRECT), shares(firstViewDetail, "src", null),
                shares(firstViewDetail, "tz", null), shares(firstViewDetail, "dev", null),
                shares(firstViewDetail, "lang", null), verdicts);
    }

    /** {@code post:manifest,ref:reddit.com} → пары «ключ — значение»; непонятное пропускается. */
    static Map<String, String> parse(String detail) {
        Map<String, String> pairs = new HashMap<>();
        if (detail == null) {
            return pairs;
        }
        for (String part : detail.split(",")) {
            int colon = part.indexOf(':');
            if (colon > 0 && colon < part.length() - 1) {
                pairs.put(part.substring(0, colon).trim(), part.substring(colon + 1).trim());
            }
        }
        return pairs;
    }

    /** Признак первого просмотра каждого посетителя — по убыванию; без признака — {@code missing} или мимо. */
    private static List<BlogStatsDto.Share> shares(Map<String, Map<String, String>> firstViewDetail, String key,
                                                   String missing) {
        Map<String, Integer> counts = new HashMap<>();
        for (Map<String, String> detail : firstViewDetail.values()) {
            String value = detail.getOrDefault(key, missing);
            if (value != null && !value.isBlank()) {
                counts.merge(value, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new BlogStatsDto.Share(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(BlogStatsDto.Share::visitors).reversed()
                        .thenComparing(BlogStatsDto.Share::key))
                .toList();
    }

    private static Integer seconds(String value) {
        if (value == null) {
            return null;
        }
        try {
            int sec = Integer.parseInt(value);
            return sec > 0 && sec <= MAX_SECONDS ? sec : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Медиана, а не среднее: одна забытая вкладка не должна делать из пяти секунд пять минут. */
    static Integer median(List<Integer> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Integer> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }

    private static final class PostTally {
        int views;
        final Set<String> visitors = new HashSet<>();
        final Set<String> readers = new HashSet<>();
        final Set<String> clickers = new HashSet<>();
        final List<Integer> seconds = new ArrayList<>();
    }
}
