package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Изученное здание — текущей стройкой всем колониям империи, где оно по силам (20.10.2026, галочка «К постройке»
 * в сцене прорыва в науке).
 *
 * @param projectCode код здания из справочника
 */
public record BuildNowRequest(
        @NotBlank
        String accessToken,

        @NotBlank
        String projectCode
) {
}
