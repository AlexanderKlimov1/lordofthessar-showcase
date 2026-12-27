package com.sddnw.server.dto;

import java.util.UUID;

/**
 * Шпион империи — п. 13.
 *
 * @param mission      задание кодом: HOME, STEAL_TECH, SABOTAGE
 * @param missionLabel то же по-русски
 * @param missionCost  во сколько очков обходится операция; у работы дома — ноль
 * @param points       удача операции за ход в процентах (броски MOO II); пусто — агент дома или на защите
 * @param targetName   к кому отправлен; пусто — агент дома
 */
public record SpyDto(
        UUID id,
        String mission,
        String missionLabel,
        Integer missionCost,
        Integer points,
        UUID targetPlayerId,
        String targetName,
        Integer createdTurn
) {
}
