package com.sddnw.server.service;

import com.sddnw.server.config.AuthProperties;
import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.repository.history.AccountSessionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Новый пароль администратора — только по отметке миграции (152): без отметки запуск пароль не трогает,
 * с отметкой выдаёт новый, гасит пропуска, снимает отметку и рассылает пароль по всем адресам.
 */
class AdminAccountInitializerTest {

    private static final String MAILS = "first@example.test, second@example.test";

    @TempDir
    Path dir;

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final AccountSessionRepository sessions = mock(AccountSessionRepository.class);
    private final MailService mail = mock(MailService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    private AdminAccountInitializer initializer() {
        AuthProperties properties = new AuthProperties("admin", dir.resolve("admin.txt").toString(), 30, 48,
                "sddnw@localhost", "http://localhost:5173", dir.toString(), 5, 20, 15, 5, 10, Boolean.TRUE);
        return new AdminAccountInitializer(accounts, sessions, properties, mail, Messages.standalone(), MAILS);
    }

    private AccountEntity admin(Boolean renew) {
        AccountEntity admin = new AccountEntity();
        admin.setId(UUID.randomUUID());
        admin.setLogin("admin");
        admin.setRole(AccountRole.ADMIN);
        admin.setPasswordHash(encoder.encode("old-password"));
        admin.setPasswordRenew(renew);
        when(accounts.findByLoginIgnoreCase("admin")).thenReturn(Optional.of(admin));
        return admin;
    }

    @Test
    @DisplayName("без отметки миграции пароль администратора остаётся прежним и писем нет")
    void keepsPasswordWithoutMark() {
        AccountEntity admin = admin(Boolean.FALSE);
        String before = admin.getPasswordHash();

        initializer().run(null);

        assertEquals(before, admin.getPasswordHash());
        verify(accounts, never()).save(any());
        verify(sessions, never()).deleteByAccountId(any());
        verify(mail, never()).sendSecret(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("отметка миграции: новый пароль хешем, пропуска гаснут, отметка снята, письмо на оба адреса")
    void renewsPasswordByMark() {
        when(mail.sendSecret(anyString(), anyString(), anyString(), anyString())).thenReturn(Boolean.TRUE);
        AccountEntity admin = admin(Boolean.TRUE);

        initializer().run(null);

        assertFalse(admin.getPasswordRenew());
        assertFalse(encoder.matches("old-password", admin.getPasswordHash()));
        verify(accounts).save(admin);
        verify(sessions).deleteByAccountId(admin.getId());

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(mail).sendSecret(eq("first@example.test"), anyString(), text.capture(), anyString());
        verify(mail).sendSecret(eq("second@example.test"), anyString(), anyString(), anyString());
        verify(mail, times(2)).sendSecret(anyString(), anyString(), anyString(), anyString());

        // В письме — тот самый пароль, которому соответствует новый хеш.
        Matcher password = Pattern.compile("Пароль: (\\S+)").matcher(text.getValue());
        assertTrue(password.find(), text.getValue());
        assertTrue(encoder.matches(password.group(1), admin.getPasswordHash()));
        assertTrue(admin.getPasswordHash().startsWith("$2"));
    }
}
