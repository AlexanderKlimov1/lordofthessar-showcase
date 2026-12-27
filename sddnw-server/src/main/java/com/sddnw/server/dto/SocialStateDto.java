package com.sddnw.server.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Состояние соцблока входной сцены — одним ответом на один пульс (22.12.2026): список
 * игроков выбранной вкладки и новые сообщения чата. Поллинг меню спрашивает раз в
 * {@link com.sddnw.server.service.SocialRules#POLL_SECONDS} секунд, и лишних запросов
 * ему не нужно.
 *
 * @param players  строки выбранной вкладки: друзья и/или онлайн, сортировка вкладкой
 * @param messages новые сообщения чата после названного идентификатора (хвост ленты
 *                 новоприбывшему)
 */
public record SocialStateDto(
        List<SocialPlayerDto> players,
        List<SocialMessageDto> messages
) {

    /**
     * Строка списка игроков: псевдоним (имя при регистрации, не почта), онлайн ли, когда
     * был, друг ли, замьючен ли. Гость приходит ролью — подпись «Гость 4821» собирает
     * клиент, как и в остальной игре.
     */
    public record SocialPlayerDto(
            java.util.UUID id,
            String name,
            String role,
            Boolean online,
            /** Когда последний раз был онлайн; у находящегося в сети — «сейчас». */
            OffsetDateTime lastSeen,
            Boolean friend,
            Boolean muted
    ) {
    }

    /** Реплика чата: имя автора — снапшотом, запись могла быть удалена (см. сущность). */
    public record SocialMessageDto(
            Long id,
            java.util.UUID authorId,
            String authorName,
            String authorRole,
            String text,
            OffsetDateTime createdAt,
            Boolean fromFriend
    ) {
    }
}
