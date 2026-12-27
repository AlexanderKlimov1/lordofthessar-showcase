package com.sddnw.server.dto;

/**
 * Места ступени доступа — ролевая модель (25.10.2026): сколько записей держат ступень и сколько мест всего (пусто —
 * без счёта). Показывается администратору у выбора ступени.
 */
public record TierSeatsDto(String tier, Integer taken, Integer seats) {
}
