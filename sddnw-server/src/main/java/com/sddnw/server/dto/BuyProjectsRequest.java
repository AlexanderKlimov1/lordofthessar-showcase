package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

/**
 * Выкуп стройки набору колоний — п. 10 (20.10.2026): все или ни одной.
 *
 * @param planetIds колонии, чья текущая стройка выкупается
 */
public record BuyProjectsRequest(
        @NotBlank
        String accessToken,

        @NotEmpty
        List<UUID> planetIds
) {
}
