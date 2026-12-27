package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Заселение планеты готовой колониальной базой — п. 4.1.
 *
 * @param targetPlanetId планета, которую заселяют: свободная и пригодная для жизни
 *                       планета той же системы, где стоит построившая базу колония
 * @param buildTemplateId сохранённый порядок стройки новой колонии (21.10.2026); пусто — порядок
 *                        по умолчанию для колоний с базы, если он отмечен
 * @param noBuildTemplate новой колонии порядок не закладывать вовсе, даже по умолчанию
 */
public record ColonizeRequest(
        @NotBlank
        String accessToken,

        @NotNull
        UUID targetPlanetId,

        UUID buildTemplateId,

        Boolean noBuildTemplate
) {
}
