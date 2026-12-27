package com.sddnw.server.dto;

import java.util.List;
import java.util.UUID;

/**
 * Флот игрока в звёздной системе или в пути к ней — п. 8.
 * <p>
 * У флота в пути {@code starSystemId} — это система вылета: она же начало линии полёта
 * на карте. Где именно флот сейчас, клиент считает сам по номерам ходов вылета и прибытия:
 * сервер шлёт маршрут и сроки, а не координаты, — на карте флот идёт по прямой.
 *
 * @param ships      кораблей в строю всего
 * @param initiative инициатива флота: по ней решают, кто первым выбирает бой при встрече
 * @param power      боевая сила флота: сумма сил его кораблей
 * @param speed      скорость флота в парсеках за ход — по самому медленному кораблю
 * @param rangeParsecs дальность ЭТОГО флота в парсеках от ближайшей своей колонии — п. 8:
 *                   топливо даёт империя, а дополнительные баки — модуль корабля, и идёт
 *                   дальность по самому короткому кораблю строя
 * @param composition из каких проектов флот собран
 * @param targetSystemId куда летит; пусто — флот стоит в системе
 * @param targetSystemName название системы назначения; у неразведанной его нет
 * @param departureTurn ход вылета
 * @param arrivalTurn ход, на котором флот окажется на месте
 */
public record FleetGroupDto(
        UUID id,
        UUID starSystemId,
        String systemName,
        Integer ships,
        Integer initiative,
        Integer power,
        Integer speed,
        Integer rangeParsecs,
        List<FleetShipDto> composition,
        UUID targetSystemId,
        String targetSystemName,
        Integer departureTurn,
        Integer arrivalTurn,
        Boolean autoExplore,
        /** Имя флота (пункт 141); пусто — безымянный. */
        String name,
        /** Бои флота, выигранные и проигранные (пункт 141). */
        Integer battlesWon,
        Integer battlesLost,
        /**
         * Флот в пути слышит приказ сейчас — п. 8: гиперпространственная связь или близость своей
         * орбитальной базы ({@code FlightRules.canOrder}). У стоящего флота — пусто.
         */
        Boolean orderable,
        /**
         * Полёт отдан на этом ходу и ещё не начался (22.10.2026): его можно отменить — флот
         * останется у звезды вылета, — даже когда сменить цель нельзя ({@code orderable}).
         */
        Boolean cancelable
) {
}
