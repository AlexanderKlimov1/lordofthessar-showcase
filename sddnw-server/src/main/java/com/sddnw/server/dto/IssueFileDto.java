package com.sddnw.server.dto;

import java.util.UUID;

/** Файл задачи трекера без байтов: имя, вид и размер; сами байты — по {@code /api/issues/{id}/files/{fileId}}. */
public record IssueFileDto(UUID id, String fileName, String contentType, Integer size) {
}
