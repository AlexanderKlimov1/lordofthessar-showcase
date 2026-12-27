package com.sddnw.server.dto;

import java.time.OffsetDateTime;

/**
 * Работает ли регистрация — {@code MailHealth}, 27.10.2026. Время проверок и причина сбоя — только
 * администратору: посетителю и внешней проверке хватает «работает или нет».
 *
 * @param status        {@code UP} — письма с подтверждением уходят, {@code DOWN} — нет
 * @param mode          {@code SMTP} — настоящая почта, {@code OUTBOX} — письма ложатся в исходящие сервера
 * @param since         с какого времени держится нынешнее состояние
 * @param checkedAt     последняя проверка входа на SMTP
 * @param lastSentAt    последнее ушедшее письмо
 * @param lastFailureAt последнее сорвавшееся письмо
 * @param reason        почему не работает — ответ почтового сервера
 */
public record RegistrationHealthDto(
        String status,
        String mode,
        OffsetDateTime since,
        OffsetDateTime checkedAt,
        OffsetDateTime lastSentAt,
        OffsetDateTime lastFailureAt,
        String reason
) {
}
