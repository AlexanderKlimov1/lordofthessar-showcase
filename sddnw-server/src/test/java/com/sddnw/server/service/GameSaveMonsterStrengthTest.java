package com.sddnw.server.service;

import com.sddnw.server.domain.enums.SpaceMonster;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Сила сторожа из слепка партии — п. 11.1: с 22.10.2026 она меряется составом оригинала, и
 * сохранение, снятое раньше, поднимается с той же ДОЛЕЙ раны, а не с тем же числом — иначе целый
 * дракон старого слепка (800) встал бы в систему почти добитым (из 8797).
 */
class GameSaveMonsterStrengthTest {

    @Test
    @DisplayName("Прежний слепок: целый сторож остаётся целым, раненый — раненым в той же доле")
    void legacySnapshotKeepsTheShare() {
        assertEquals(SpaceMonster.DRAGON.getStrength(),
                GameSaveService.monsterStrength(SpaceMonster.DRAGON, 800, null));
        assertEquals(SpaceMonster.AMOEBA.getStrength() / 2,
                GameSaveService.monsterStrength(SpaceMonster.AMOEBA, 60, null));
        assertEquals(1, GameSaveService.monsterStrength(SpaceMonster.GUARDIAN, 1, 102154 * 1000),
                "добитый до последней чешуйки сторож остаётся живым");
    }

    @Test
    @DisplayName("Нынешний слепок поднимается как есть; пустое и ноль не трогаются")
    void currentSnapshotIsUntouched() {
        assertEquals(1234, GameSaveService.monsterStrength(SpaceMonster.HYDRA, 1234,
                SpaceMonster.HYDRA.getStrength()));
        assertNull(GameSaveService.monsterStrength(SpaceMonster.HYDRA, null, null));
        assertEquals(0, GameSaveService.monsterStrength(SpaceMonster.HYDRA, 0, null));
        assertNull(GameSaveService.monsterStrength(null, null, null));
    }
}
