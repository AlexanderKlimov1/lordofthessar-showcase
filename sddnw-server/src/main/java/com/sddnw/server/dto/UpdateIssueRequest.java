package com.sddnw.server.dto;

/** Разбор задачи: приоритет и/или статус; пустое поле не меняется. */
public record UpdateIssueRequest(String priority, String status) {
}
