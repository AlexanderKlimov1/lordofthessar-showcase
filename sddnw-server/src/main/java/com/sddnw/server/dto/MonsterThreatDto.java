package com.sddnw.server.dto;

import java.util.UUID;

/**
 * Чудище налёта на подлёте к колонии игрока — п. 11.1 (23.10.2026, журнал, пункт 45).
 *
 * @param effectId  событие: по нему откупаются от дракона
 * @param planetId  на какую колонию идёт
 * @param monster   кто летит: AMOEBA, CRYSTAL, EEL, HYDRA, DRAGON
 * @param monsterLabel его имя на языке игрока
 * @param turnsLeft через сколько ходов придёт
 * @param bribe     откуп в gc — только у дракона; пусто — откупиться нельзя
 */
public record MonsterThreatDto(UUID effectId, UUID planetId, String monster, String monsterLabel, Integer turnsLeft,
                               Integer bribe) {
}
