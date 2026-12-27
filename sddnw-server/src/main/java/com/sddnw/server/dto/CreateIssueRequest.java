package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Новая задача трекера — со страницы {@code /issues} или из игры (тогда с партией, ходом и версией клиента).
 * Приоритет необязателен и принимается только от тех, кто разбирает задачи.
 */
public record CreateIssueRequest(
        @NotBlank String kind,
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 20000) String description,
        @Size(max = 10000) String expected,
        @Size(max = 10000) String actual,
        String priority,
        UUID gameId,
        Integer turn,
        @Size(max = 64) String clientVersion
) {
}
