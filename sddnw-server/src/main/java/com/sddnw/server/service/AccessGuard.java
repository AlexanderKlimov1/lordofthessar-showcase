package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.enums.AccessTier;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.domain.enums.GalaxySize;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.web.error.ForbiddenException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Граница ступеней доступа на сервере — ролевая модель (25.10.2026; backlog-promo, пункт 42).
 * <p>
 * Клиент только гасит недоступное: запрос новичок шлёт сам, и огромную галактику он заказал бы одной строкой. Поэтому
 * проверка стоит на всех входах в партию — создание, вход в чужое лобби (и по приглашению), подъём сохранения — и у
 * библиотек проектов кораблей и порядков стройки. Гостя здесь не касается: его партию назначает
 * {@link GuestGameRules}, а в чужие он не входит вовсе ({@code requireRegistered}).
 * <p>
 * Отказ — ключом, который называет ступень, открывающую нужное, а не «нельзя».
 */
@Component
public class AccessGuard {

    private final AccountService accountService;
    private final AccountRepository accounts;

    public AccessGuard(AccountService accountService, AccountRepository accounts) {
        this.accountService = accountService;
        this.accounts = accounts;
    }

    /** Новичку — только малая и средняя галактика. */
    public void requireGalaxy(AccountEntity account, GalaxySize size) {
        if (account.getRole() == AccountRole.GUEST) {
            return;
        }
        if (!accountService.tier(account).allows(size)) {
            throw new ForbiddenException("access.noviceGalaxy");
        }
    }

    /** То же по номеру записи — там, где запись в руках только номером (вход в лобби, сохранение). */
    public void requireGalaxy(UUID accountId, GalaxySize size) {
        if (accountId != null) {
            accounts.findById(accountId).ifPresent(account -> requireGalaxy(account, size));
        }
    }

    /** Сохранять в библиотеку проекты кораблей и порядки стройки — не новичку. */
    public AccountEntity requireLibrary(AccountEntity account) {
        if (!Boolean.TRUE.equals(accountService.tier(account).fullGame())) {
            throw new ForbiddenException("access.noviceLibrary");
        }
        return account;
    }

    /** Ступень записи — для тех, кому нужно решить, а не отказать. */
    public AccessTier tier(AccountEntity account) {
        return accountService.tier(account);
    }
}
