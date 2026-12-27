package com.sddnw.server.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Реплика личной переписки (22.12.2026): видят её только двое — отправитель и адресат.
 * Имя автора — снапшотом, запись могла быть удалена (см. сущность). Мьют действует и
 * здесь: реплики замьюченного в переписку не приходят — «не получать от него сообщений»
 * из слов хозяина проекта охватывает и личку.
 */
public record DirectMessageDto(
        Long id,
        UUID fromId,
        String authorName,
        String authorRole,
        String text,
        OffsetDateTime createdAt
) {
}
