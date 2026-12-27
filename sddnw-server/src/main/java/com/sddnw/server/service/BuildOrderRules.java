package com.sddnw.server.service;

import com.sddnw.server.domain.ColonyProject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Место здания в очереди по активному порядку стройки — 22.10.2026, решение хозяина проекта.
 * <p>
 * Здание из порядка, которому не хватало технологии, после прорыва встаёт туда, где ему следовало
 * быть: сразу за последней ещё не сделанной строкой порядка, что стоит перед ним (она в очереди).
 * Если ни одной такой не осталось — место пропущено, и здание встаёт сразу за текущей стройкой,
 * то есть первым в очередь. Прежнее не вытесняется: полная очередь здание не принимает.
 * <p>
 * Чистое правило без базы и сервисов: его зовёт {@code ColonyService.orderResearched}, а держат
 * юнит-тесты.
 */
public final class BuildOrderRules {

    private BuildOrderRules() {
    }

    /** Новая очередь и здания, вставшие в неё. */
    public record Placed(List<String> queue, List<String> laid) {
    }

    /**
     * @param order   активный порядок колонии, коды по порядку
     * @param current текущая стройка тем кодом, каким она стоит в очереди
     * @param queue   очередь колонии
     * @param opened  здания, которые прорыв сделал строимыми на этой колонии (ещё не построены)
     */
    public static Placed place(List<String> order, String current, List<String> queue, Set<String> opened) {
        List<String> next = new ArrayList<>(queue);
        List<String> laid = new ArrayList<>();
        for (int at = 0; at < order.size(); at++) {
            String code = order.get(at);
            if (!opened.contains(code) || code.equals(current) || next.contains(code)
                    || next.size() >= ColonyProject.QUEUE_LIMIT) {
                continue;
            }
            int place = 0;
            for (int before = 0; before < at; before++) {
                int pending = next.lastIndexOf(order.get(before));
                if (pending >= 0) {
                    place = Math.max(place, pending + 1);
                }
            }
            next.add(place, code);
            laid.add(code);
        }
        return new Placed(next, laid);
    }
}
