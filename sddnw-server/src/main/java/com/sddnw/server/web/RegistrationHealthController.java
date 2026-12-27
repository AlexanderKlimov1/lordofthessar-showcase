package com.sddnw.server.web;

import com.sddnw.server.dto.RegistrationHealthDto;
import com.sddnw.server.service.AccountService;
import com.sddnw.server.service.MailHealth;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Работает ли регистрация — {@link MailHealth}, 27.10.2026. Открыто всем: экран регистрации предупреждает
 * посетителя заранее, а внешняя проверка ({@code curl -f}) видит сбой по коду 503. Подробности — администратору.
 */
@RestController
@RequestMapping("/api/health/registration")
public class RegistrationHealthController {

    private final MailHealth health;
    private final AccountService accounts;

    public RegistrationHealthController(MailHealth health, AccountService accounts) {
        this.health = health;
        this.accounts = accounts;
    }

    @GetMapping
    public ResponseEntity<RegistrationHealthDto> state() {
        RegistrationHealthDto state = health.state(Boolean.FALSE);
        return ResponseEntity.status(Boolean.TRUE.equals(health.up()) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(state);
    }

    @GetMapping("/detail")
    public RegistrationHealthDto detail(@AccountToken String accountToken) {
        accounts.requireAdmin(accountToken);
        return health.state(Boolean.TRUE);
    }
}
