package com.sddnw.server.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Корень сервера отдаёт собранный клиент — `sddnw-client/dist`.
 * <p>
 * Публиковать наружу dev-сервер Vite нельзя: он раздаёт исходники проекта, ничего ни у
 * кого не спрашивает и вдобавок проксирует API. Наружу смотрит этот сервер и только он —
 * игра и её API приходят тогда с одного источника, поэтому клиенту хватает
 * относительного `/api`, а CORS для публикации не нужен вовсе. Сами файлы сборки
 * раздаются обычным обработчиком статики (`spring.web.resources.static-locations`).
 * <p>
 * Почему одной статики мало и понадобилась пересылка: «страницу приветствия» Spring Boot
 * ищет index.html <b>один раз, при старте</b>. Сервер поднимают до первой сборки клиента —
 * и корень отвечал бы 404 до перезапуска, хотя dist давно собран. Пересылка ищет файл на
 * каждый запрос, и собранная сборка подхватывается сама.
 */
@Controller
public class ClientPageController {

    @GetMapping("/")
    public String index() {
        return "forward:/index.html";
    }

    /**
     * Блог разработчика — backlog-promo, пункт 51. Страницы собирает {@code scripts/build-blog.mjs} в
     * {@code dist/blog}, а здесь — только короткие адреса: на {@code /blog/manifest} ведут ссылки с DTF, Хабра и
     * Reddit, и {@code .html} в них лишний. Имя записи — латиница, цифры и дефис, как у файла поста, поэтому
     * пересылка не выйдет за папку блога.
     */
    @GetMapping({"/blog", "/blog/"})
    public String blog() {
        return "forward:/blog/index.html";
    }

    /**
     * Трекер задач и ошибок (25.10.2026): та же сборка клиента, что и игра, — клиент по адресу рисует трекер вместо
     * игры. Номер задачи — в адресе, чтобы ссылкой на задачу можно было поделиться.
     */
    @GetMapping({"/issues", "/issues/", "/issues/{number:[0-9]+}"})
    public String issues() {
        return "forward:/index.html";
    }

    @GetMapping("/blog/{slug:[a-z0-9-]+}")
    public String blogPost(@PathVariable String slug) {
        return "forward:/blog/" + slug + ".html";
    }
}
