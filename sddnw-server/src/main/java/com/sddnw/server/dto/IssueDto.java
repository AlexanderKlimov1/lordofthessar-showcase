package com.sddnw.server.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Задача трекера {@code /issues} (25.10.2026). В списке — без описания и файлов ({@code files} пусто, есть
 * {@code fileCount}); в карточке — целиком.
 *
 * @param canTriage может ли смотрящий выставлять приоритет и статус (отец-основатель, сооснователь, альфа-тестер,
 *                  администратор)
 * @param canAttach может ли смотрящий прикладывать файлы — автор задачи и те же, кто разбирает
 */
public record IssueDto(
        Long id,
        String kind,
        String title,
        String description,
        String expected,
        String actual,
        String priority,
        String status,
        UUID authorId,
        String authorName,
        String authorTier,
        UUID gameId,
        Integer turn,
        String clientVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        Integer fileCount,
        List<IssueFileDto> files,
        Boolean canTriage,
        Boolean canAttach
) {
}
