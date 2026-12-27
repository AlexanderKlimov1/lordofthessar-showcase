package com.sddnw.server.service;

import com.sddnw.server.domain.enums.AccessTier;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.domain.enums.GalaxySize;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ступени доступа — ролевая модель (25.10.2026). Ошибка здесь не видна на экране: новичок молча получает большие
 * галактики, а купивший — стену.
 */
class AccessTierTest {

    @Test
    @DisplayName("Ступень — старшее из действующих прав; без права — новичок")
    void tierFromEntitlements() {
        assertEquals(AccessTier.NOVICE, AccessTier.of(AccountRole.PLAYER, List.of()));
        assertEquals(AccessTier.NOVICE, AccessTier.of(AccountRole.PLAYER, List.of("SUPPORTER")),
                "пожертвование ступени не даёт");
        assertEquals(AccessTier.PLAYER, AccessTier.of(AccountRole.PLAYER, List.of("PLAYER")));
        assertEquals(AccessTier.CO_FOUNDER, AccessTier.of(AccountRole.PLAYER, List.of("PLAYER", "CO_FOUNDER")));
        assertEquals(AccessTier.FOUNDER, AccessTier.of(AccountRole.ADMIN, List.of()), "хозяин сервера без стен");
        assertEquals(AccessTier.PLAYER, AccessTier.of(AccountRole.MODERATOR, List.of()), "служба без стены новичка");
        assertEquals(AccessTier.GUEST, AccessTier.of(AccountRole.GUEST, List.of("PLAYER")));
    }

    @Test
    @DisplayName("Новичку — малая и средняя галактика и без библиотеки, игроку — всё")
    void noviceLimits() {
        assertTrue(AccessTier.NOVICE.allows(GalaxySize.SMALL));
        assertTrue(AccessTier.NOVICE.allows(GalaxySize.MEDIUM));
        assertFalse(AccessTier.NOVICE.allows(GalaxySize.LARGE));
        assertFalse(AccessTier.NOVICE.allows(GalaxySize.HUGE));
        assertFalse(AccessTier.NOVICE.fullGame());
        assertTrue(AccessTier.PLAYER.allows(GalaxySize.HUGE));
        assertTrue(AccessTier.PLAYER.fullGame());
    }

    @Test
    @DisplayName("Всё, кроме администрирования, — основателям и альфа-тестерам; мест — сто и десять")
    void everythingAndSeats() {
        assertTrue(AccessTier.FOUNDER.everything());
        assertTrue(AccessTier.CO_FOUNDER.everything());
        assertTrue(AccessTier.ALPHA_TESTER.everything());
        assertFalse(AccessTier.PLAYER.everything());
        assertEquals(100, AccessTier.CO_FOUNDER.seats());
        assertEquals(10, AccessTier.ALPHA_TESTER.seats());
        assertEquals(null, AccessTier.PLAYER.seats());
    }
}
