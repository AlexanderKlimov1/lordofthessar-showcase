package com.sddnw.server.dto;

import java.util.List;
import java.util.UUID;

/**
 * Импортированный файл реплея (п. 10, 21.12.2026): он уже лежит на сервере и ждёт выбора
 * точки подъёма — ходы со снапшоками перечислены здесь.
 *
 * @param id    опознаватель файла на сервере: им и выбирают ход подъёма
 * @param name  название партии, взятое из файла
 * @param turns ходы со снапшоками — с любого из них партия поднимается
 */
public record ReplayImportDto(UUID id, String name, List<Integer> turns) {
}
