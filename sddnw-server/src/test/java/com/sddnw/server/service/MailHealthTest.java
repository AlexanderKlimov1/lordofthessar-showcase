package com.sddnw.server.service;

import com.sddnw.server.dto.RegistrationHealthDto;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Проверка почты и регистрации — {@link MailHealth}, 27.10.2026 (сбой 26.10: отозванный пароль приложения Gmail). */
class MailHealthTest {

    /** Почтовый сервер, вход на который проходит или нет — смотря по флагу. */
    static class Smtp extends JavaMailSenderImpl {
        boolean accepts = true;

        @Override
        public void testConnection() throws MessagingException {
            if (!accepts) {
                throw new AuthenticationFailedException("535-5.7.8 Username and Password not accepted");
            }
        }
    }

    private ObjectProvider<JavaMailSender> provider(JavaMailSender sender) {
        return new ObjectProvider<>() {
            @Override
            public JavaMailSender getObject(Object... args) {
                return sender;
            }

            @Override
            public JavaMailSender getIfAvailable() {
                return sender;
            }

            @Override
            public JavaMailSender getIfUnique() {
                return sender;
            }

            @Override
            public JavaMailSender getObject() {
                return sender;
            }
        };
    }

    @Test
    @DisplayName("Отозванный пароль: проверка входа закрывает регистрацию, причина — только администратору")
    void revokedPasswordIsDown() {
        Smtp smtp = new Smtp();
        MailHealth health = new MailHealth(provider(smtp), "smtp.gmail.com");
        smtp.accepts = false;

        health.scheduledProbe();

        RegistrationHealthDto open = health.state(Boolean.FALSE);
        assertEquals("DOWN", open.status());
        assertEquals("SMTP", open.mode());
        assertNull(open.reason(), "ответ почтового сервера посетителю знать незачем");
        RegistrationHealthDto detail = health.state(Boolean.TRUE);
        assertEquals("535-5.7.8 Username and Password not accepted", detail.reason());
        assertNotNull(detail.checkedAt());
    }

    @Test
    @DisplayName("Пароль заменили — следующая проверка открывает регистрацию сама")
    void recoversByItself() {
        Smtp smtp = new Smtp();
        MailHealth health = new MailHealth(provider(smtp), "smtp.gmail.com");
        smtp.accepts = false;
        health.scheduledProbe();
        smtp.accepts = true;

        health.scheduledProbe();

        assertEquals("UP", health.state(Boolean.TRUE).status());
        assertNull(health.state(Boolean.TRUE).reason());
    }

    @Test
    @DisplayName("Сорвалось одно письмо, а вход проходит — почта исправна (чужой адрес отвергает и исправная)")
    void oneRejectedLetterIsNotAnOutage() {
        MailHealth health = new MailHealth(provider(new Smtp()), "smtp.gmail.com");

        health.failed("550 No such user");

        assertEquals("UP", health.state(Boolean.TRUE).status());
        assertNotNull(health.state(Boolean.TRUE).lastFailureAt());
    }

    @Test
    @DisplayName("Письмо не ушло и вход не проходит — регистрация закрыта сразу, не ждёт плановой проверки")
    void failedLetterChecksAtOnce() {
        Smtp smtp = new Smtp();
        smtp.accepts = false;
        MailHealth health = new MailHealth(provider(smtp), "smtp.gmail.com");

        health.failed("Authentication failed");

        assertEquals("DOWN", health.state(Boolean.FALSE).status());
    }

    @Test
    @DisplayName("Без почтового сервера письма ложатся в исходящие — регистрация работает")
    void outboxIsUp() {
        Smtp smtp = new Smtp();
        smtp.accepts = false;
        MailHealth health = new MailHealth(provider(smtp), "");

        health.scheduledProbe();

        assertEquals("UP", health.state(Boolean.FALSE).status());
        assertEquals("OUTBOX", health.state(Boolean.FALSE).mode());
    }
}
