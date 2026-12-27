package com.sddnw.server.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Сводка посетителей блога разработчика — раздел «Visitors» панели администратора (backlog-promo, пункт 62).
 * <p>
 * Посетитель — случайный номер браузера, тот же, что у воронки игры: так видно, кто из читателей дошёл до хода в
 * партии. Браузеры администратора и модераторов в сводку не входят.
 *
 * @param days          за сколько последних дней
 * @param views         просмотров записей и списка
 * @param visitors      разных браузеров
 * @param readers       дочитали хоть одну запись до конца
 * @param playClicks    нажали «Играть» в блоге
 * @param players       читатели, сделавшие после этого ход в партии
 * @param medianSeconds медиана времени на странице, секунд (по просмотрам, где оно известно)
 * @param staffExcluded сколько браузеров администратора и модераторов не вошло в сводку
 * @param verdicts      посетителей блога за срок по приговору — {@code HUMAN}, {@code BOT}, {@code UNCLEAR}, {@code STAFF}
 *                      (backlog-promo, пункт 63), до фильтра раздела
 */
public record BlogStatsDto(
        Integer days,
        Integer views,
        Integer visitors,
        Integer readers,
        Integer playClicks,
        Integer players,
        Integer medianSeconds,
        Integer staffExcluded,
        List<Day> daily,
        List<Post> posts,
        List<Share> referrers,
        List<Share> sources,
        List<Share> regions,
        List<Share> devices,
        List<Share> languages,
        List<Share> verdicts
) {

    /** Просмотры и посетители за день (UTC). */
    public record Day(LocalDate day, Integer views, Integer visitors) {
    }

    /** Одна запись блога; {@code post} — её имя в адресе ({@code index} — список записей). */
    public record Post(String post, Integer views, Integer visitors, Integer readers, Integer playClicks,
                       Integer players, Integer medianSeconds) {
    }

    /** Доля посетителей с этим признаком: откуда пришли, метка кампании, часовой пояс, устройство, язык. */
    public record Share(String key, Integer visitors) {
    }
}
