package com.sddnw.server.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Посетитель в разделе «Visitors» — backlog-promo, пункт 63: путь одного браузера и приговор, человек он или бот.
 *
 * @param visitor    случайный номер браузера (тот же, что в воронке)
 * @param verdict    {@code HUMAN}, {@code BOT}, {@code UNCLEAR} или {@code STAFF} — браузер администратора и модераторов
 * @param reasons    почему так решено — коды ({@code turn}, {@code input}, {@code ua-bot}…), текст — на клиенте
 * @param browser    короткое имя браузера и системы ({@code Chrome 130 · Windows}) или имя робота
 * @param userAgent  строка браузера целиком; пусто — запрос пришёл без неё
 * @param blogViews  просмотров блога
 * @param posts      какие записи открывал ({@code index} — список)
 * @param read       дочитал хоть одну запись
 * @param maxSeconds дольше всего пробыл на странице блога, секунд
 * @param played     нажал «Играть» в блоге
 * @param maxTurn    до какого хода дошёл в партии; пусто — ходов не было
 * @param entered    вошёл в игру: гостем, своей записью или по приглашению
 * @param input      живой ввод на странице: мышь, касание, клавиши
 * @param webdriver  браузер сам сказал, что им управляет программа
 * @param lastStep   последний шаг воронки — где ушёл
 */
public record VisitorDto(
        String visitor,
        String verdict,
        List<String> reasons,
        String browser,
        String userAgent,
        OffsetDateTime firstSeen,
        OffsetDateTime lastSeen,
        Integer steps,
        Integer blogViews,
        List<String> posts,
        Boolean read,
        Integer maxSeconds,
        Boolean played,
        Integer maxTurn,
        Boolean entered,
        Boolean input,
        Boolean webdriver,
        String role,
        String referrer,
        String source,
        String device,
        String language,
        String timeZone,
        String lastStep,
        /** Заходов на главную страницу домена ({@code site.view}, 26.10.2026). */
        Integer siteViews
) {
}
