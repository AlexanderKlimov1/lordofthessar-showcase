package com.sddnw.server.service;

import com.sddnw.server.config.AuthProperties;
import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.repository.history.AccountSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Администратор игры — п. 3.1: заводится сам при первом запуске сервера.
 * <p>
 * Регистрацию он не проходит и почту не подтверждает: иначе в игру нельзя было бы войти
 * вообще, пока не настроен почтовый сервер. Пароль случайный и в базе лежит хешем, а в
 * открытом виде он попадает ровно в один файл ({@code sddnw.auth.admin-file}) — прочитать
 * его больше негде, восстановить нельзя.
 * <p>
 * <b>Пароль пишется один раз.</b> Пока запись администратора в базе есть, файл не
 * трогается и новый пароль не выдаётся: иначе каждый перезапуск сервера менял бы пароль
 * под ногами у того, кто им уже пользуется.
 * <p>
 * <b>Запись администратора не удаляется</b> (20.10.2026, решение хозяина проекта): ни
 * модератором, ни им самим, ни запросом в базу — сервис отказывает, а база страхует триггером
 * (миграция 152). Новый пароль выдаёт ТОЛЬКО обновление сервера с миграцией, которая ставит
 * администратору отметку {@code password_renew}: запуск видит её, заводит случайный пароль,
 * гасит все пропуска администратора, снимает отметку и шлёт пароль письмом на адреса
 * {@code sddnw.auth.admin-mails}. Тем же письмом пароль уходит и при первом заведении записи.
 */
@Service
public class AdminAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    /**
     * Длина случайного пароля в знаках.
     * <p>
     * Двадцать знаков из набора ниже — это около 118 бит: подобрать нельзя, а перенести
     * руками в окно входа ещё можно. Двусмысленных знаков в наборе нет (ни {@code O} и
     * {@code 0}, ни {@code l} и {@code 1}): пароль читают с экрана и набирают руками.
     */
    private static final int PASSWORD_LENGTH = 20;
    private static final String ALPHABET =
            "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /** Письма администратору читают по-русски: оба адреса — хозяев проекта. */
    private static final Locale MAIL_LOCALE = Locale.forLanguageTag("ru");

    private final AccountRepository accountRepository;
    private final AccountSessionRepository sessionRepository;
    private final AuthProperties properties;
    private final MailService mailService;
    private final Messages messages;
    private final List<String> adminMails;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    public AdminAccountInitializer(AccountRepository accountRepository,
                                   AccountSessionRepository sessionRepository,
                                   AuthProperties properties,
                                   MailService mailService,
                                   Messages messages,
                                   @Value("${sddnw.auth.admin-mails:}") String adminMails) {
        this.accountRepository = accountRepository;
        this.sessionRepository = sessionRepository;
        this.properties = properties;
        this.mailService = mailService;
        this.messages = messages;
        this.adminMails = Arrays.stream(adminMails.split(","))
                .map(String::trim)
                .filter(address -> !address.isEmpty())
                .toList();
    }

    @Override
    // Транзакция постоянного источника: администратор — запись, а не часть партии.
    @Transactional("historyTransactionManager")
    public void run(ApplicationArguments args) {
        String login = properties.adminLogin();
        AccountEntity existing = accountRepository.findByLoginIgnoreCase(login).orElse(null);
        if (existing != null) {
            if (Boolean.TRUE.equals(existing.getPasswordRenew())) {
                renew(existing);
            } else {
                log.debug("Администратор {} уже заведён, пароль остаётся прежним", login);
            }
            return;
        }

        String password = password();
        AccountEntity admin = new AccountEntity();
        admin.setLogin(login);
        // Единственная запись, у которой логин не почта: почты у администратора нет
        // вовсе — он заведён сервером и регистрацию не проходит (п. 3.1).
        admin.setName(login);
        admin.setPasswordHash(passwords.encode(password));
        admin.setRole(AccountRole.ADMIN);
        // Почты у администратора нет, и подтверждать ему нечего: он заведён сервером.
        admin.setConfirmed(Boolean.TRUE);
        admin.setCreatedAt(OffsetDateTime.now());
        accountRepository.save(admin);

        write(login, password);
        mail(login, password);
    }

    /**
     * Новый пароль по отметке миграции: прежние пропуска гаснут — сброс просят, когда пароль мог
     * уйти к чужому, — а отметка снимается, чтобы следующий запуск пароль не менял.
     */
    private void renew(AccountEntity admin) {
        String password = password();
        admin.setPasswordHash(passwords.encode(password));
        admin.setPasswordRenew(Boolean.FALSE);
        accountRepository.save(admin);
        sessionRepository.deleteByAccountId(admin.getId());
        log.info("Миграция потребовала нового пароля администратора {}: выдан, прежние входы закрыты",
                admin.getLogin());
        write(admin.getLogin(), password);
        mail(admin.getLogin(), password);
    }

    /** Рассылает логин и пароль по адресам {@code sddnw.auth.admin-mails}; текст в журнал не идёт. */
    private void mail(String login, String password) {
        if (adminMails.isEmpty()) {
            log.warn("Адреса для пароля администратора не заданы (sddnw.auth.admin-mails): письмо не ушло");
            return;
        }
        String subject = messages.get(MAIL_LOCALE, "mail.admin.subject");
        String text = messages.get(MAIL_LOCALE, "mail.admin.text", login, password);
        String html = messages.get(MAIL_LOCALE, "mail.admin.html", login, password);
        for (String address : adminMails) {
            if (!Boolean.TRUE.equals(mailService.sendSecret(address, subject, text, html))) {
                log.error("Пароль администратора на {} не ушёл; он остался в файле администратора", address);
            }
        }
    }

    /** Кладёт логин и пароль в файл рядом с игрой: другого места узнать пароль нет. */
    private void write(String login, String password) {
        Path file = Path.of(properties.adminFile()).toAbsolutePath();
        String text = """
                Учётная запись администратора Lord of Thessar — п. 3.1.

                логин:  %s
                пароль: %s

                Пароль случайный и в базе лежит хешем: восстановить его нельзя. Тем же
                письмом он ушёл на адреса sddnw.auth.admin-mails. Запись администратора
                не удаляется; новый пароль выдаёт только обновление сервера с миграцией,
                которая ставит ему отметку password_renew (образец — миграция 152).
                Регистрация администратору не нужна: почту он не подтверждает.
                """.formatted(login, password);
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, text, StandardCharsets.UTF_8);
            log.info("Заведён администратор {}; логин и пароль записаны в {}", login, file);
        } catch (IOException failure) {
            // Файл не записался — пароль потерян безвозвратно, и молчать об этом нельзя:
            // отдаём его в журнал, иначе в игру не войти вовсе.
            log.error("Не удалось записать {}: {}. Пароль администратора {}: {}",
                    file, failure.getMessage(), login, password);
        }
    }

    private String password() {
        StringBuilder password = new StringBuilder(PASSWORD_LENGTH);
        for (int i = 0; i < PASSWORD_LENGTH; i++) {
            password.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return password.toString();
    }
}
