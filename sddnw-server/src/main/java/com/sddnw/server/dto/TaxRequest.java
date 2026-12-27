package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Ставка налогов империи (20.12.2026, {@code TaxRules}): процент производства колоний в казну. */
public record TaxRequest(@NotBlank String accessToken, @NotNull Integer rate) {
}
