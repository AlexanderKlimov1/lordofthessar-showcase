package com.sddnw.server.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Подъём партии из импортированного реплея с выбранного хода (п. 10, 21.12.2026).
 * <p>
 * Записи без пропуска партии: партия из реплея — НОВАЯ, и пропуска у игрока к ней ещё нет.
 * Кто поднимает, узнаёт запись ({@code X-Account-Token}), — как у файла сейва.
 *
 * @param turn ход снапшока, с которого партия продолжается
 */
public record ReplayLoadRequest(@NotNull Integer turn) {
}
