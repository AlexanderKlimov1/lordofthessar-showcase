package com.sddnw.server.service;

import com.sddnw.server.dto.RegistrationHealthDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Работает ли регистрация — 27.10.2026, решение хозяина проекта после сбоя 26.10.2026: Gmail отозвал пароль
 * приложения, письма с подтверждением перестали уходить, и новый игрок не мог зарегистрироваться — а узнали об
 * этом только из ручной проверки. Последнее удачное письмо было за двое суток до того: между ними регистрации не
 * было, и молчание почты ничем не отличалось от затишья.
 * <p>
 * Поэтому почта проверяется сама, не дожидаясь игрока: раз в {@code sddnw.mail.probe-ms} (10 минут) сервер
 * входит на SMTP тем же ящиком и паролем, что и при отправке, — соединение и вход, без письма
 * ({@link JavaMailSenderImpl#testConnection()}). Отозванный пароль, закрытый порт, недоступный узел ловятся за
 * эти минуты. Сорвавшееся настоящее письмо проверку запускает сразу: оно одно не приговор — чужой адрес может
 * отвергнуть и исправная почта, — а вход скажет, сломана ли почта целиком.
 * <p>
 * Состояние видят: администратор — плашкой в меню с причиной, посетитель — предупреждением на экране регистрации
 * до того, как заполнит форму, внешняя проверка — по {@code GET /api/health/registration} (503, когда не
 * работает). Письмом о беде сообщить нельзя: сломана как раз почта. В здоровье всего сервера
 * ({@code /actuator/health}) почта нарочно не входит — см. {@code management.health.mail} в application.yml.
 * <p>
 * Без почтового сервера письма ложатся в исходящие, и регистрация работает — состояние «в порядке».
 */
@Service
public class MailHealth {

    private static final Logger log = LoggerFactory.getLogger(MailHealth.class);

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String smtpHost;

    private Boolean up = Boolean.TRUE;
    private OffsetDateTime since = OffsetDateTime.now();
    private OffsetDateTime checkedAt;
    private OffsetDateTime lastSentAt;
    private OffsetDateTime lastFailureAt;
    private String reason;

    public MailHealth(ObjectProvider<JavaMailSender> mailSender, @Value("${spring.mail.host:}") String smtpHost) {
        this.mailSender = mailSender;
        this.smtpHost = smtpHost;
    }

    private boolean smtp() {
        return smtpHost != null && !smtpHost.isBlank();
    }

    /** Настоящее письмо ушло: почта работает, это сильнее любой проверки входа. */
    public synchronized void sent() {
        lastSentAt = OffsetDateTime.now();
        settle(Boolean.TRUE, null);
    }

    /** Настоящее письмо не ушло — проверить сразу, сломана ли почта целиком. */
    public void failed(String failure) {
        synchronized (this) {
            lastFailureAt = OffsetDateTime.now();
        }
        probe(failure);
    }

    /** Плановая проверка входа на SMTP; первая — через две минуты после запуска, когда сервер уже поднялся. */
    @Scheduled(initialDelayString = "${sddnw.mail.probe-initial-ms:120000}", fixedDelayString = "${sddnw.mail.probe-ms:600000}")
    public void scheduledProbe() {
        probe(null);
    }

    /**
     * Проверка входа. {@code sendFailure} — причина сорвавшегося письма: вход прошёл, а письмо нет — почта
     * исправна, но причину стоит видеть, поэтому она пишется в журнал, а состояние остаётся «в порядке».
     */
    public void probe(String sendFailure) {
        if (!smtp() || !(mailSender.getIfAvailable() instanceof JavaMailSenderImpl sender)) {
            return;
        }
        Boolean ok;
        String failure;
        try {
            sender.testConnection();
            ok = Boolean.TRUE;
            failure = null;
        } catch (jakarta.mail.MessagingException | RuntimeException error) {
            ok = Boolean.FALSE;
            failure = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        }
        synchronized (this) {
            checkedAt = OffsetDateTime.now();
            settle(ok, failure);
        }
        if (Boolean.TRUE.equals(ok) && sendFailure != null) {
            log.warn("Письмо не ушло, но вход на {} проходит — почта исправна: {}", smtpHost, sendFailure);
        }
    }

    private synchronized void settle(Boolean ok, String failure) {
        if (!ok.equals(up)) {
            since = OffsetDateTime.now();
            if (Boolean.TRUE.equals(ok)) {
                log.info("Почта снова работает: вход на {} проходит, регистрация открыта", smtpHost);
            } else {
                // Строка для журнала и для того, кто ищет её грепом: «РЕГИСТРАЦИЯ НЕ РАБОТАЕТ».
                log.error("РЕГИСТРАЦИЯ НЕ РАБОТАЕТ: вход на {} не проходит — письма с подтверждением не уйдут: {}",
                        smtpHost, failure);
            }
        }
        up = ok;
        reason = Boolean.TRUE.equals(ok) ? null : failure;
    }

    /** Состояние для всех: работает ли регистрация и с какого времени. Причина — только администратору. */
    public synchronized RegistrationHealthDto state(Boolean withReason) {
        return new RegistrationHealthDto(Boolean.TRUE.equals(up) ? "UP" : "DOWN", smtp() ? "SMTP" : "OUTBOX", since,
                Boolean.TRUE.equals(withReason) ? checkedAt : null,
                Boolean.TRUE.equals(withReason) ? lastSentAt : null,
                Boolean.TRUE.equals(withReason) ? lastFailureAt : null,
                Boolean.TRUE.equals(withReason) ? reason : null);
    }

    public synchronized Boolean up() {
        return up;
    }
}
