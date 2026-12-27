package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntitlementEntity;
import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.enums.AccessTier;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.dto.AccountSummaryDto;
import com.sddnw.server.dto.TierSeatsDto;
import com.sddnw.server.dto.EntitlementDto;
import com.sddnw.server.repository.history.AccountEntitlementRepository;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.web.error.BadRequestException;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Права учётных записей — backlog-promo, пункт 41.
 * <p>
 * Здесь только то, что не зависит от посредника: какие права у записи сейчас, выдача и отзыв
 * руками. Приём уведомлений об оплате (пункт 43) и проверка доступа на сервере (пункт 42) встанут
 * сюда же, когда решены путь оплаты (пункт 38) и граница «бесплатно / платно» (пункт 40): тогда
 * {@link #has} и станет той проверкой, что сейчас делает {@code requireRegistered}.
 */
@Service
public class EntitlementService {

    private static final Logger log = LoggerFactory.getLogger(EntitlementService.class);

    /**
     * Виды прав. Новый вид — строка здесь, а не новая колонка: прав будет больше.
     * <p>
     * Ролевая модель (25.10.2026, решение хозяина проекта): права-ступени носят имена {@link AccessTier} —
     * {@code FOUNDER} (отец-основатель), {@code CO_FOUNDER} (сооснователь, пакет за 100 $; прежнее право FOUNDER,
     * миграция 164), {@code ALPHA_TESTER}, {@code PLAYER} (игра без ограничений, 25 $; прежнее EARLY_ACCESS).
     * {@code SUPPORTER} — поддержал игру, ступени не даёт.
     */
    public static final Set<String> KINDS = Set.of("FOUNDER", "CO_FOUNDER", "ALPHA_TESTER", "PLAYER", "SUPPORTER");

    /** Право отца-основателя. */
    public static final String FOUNDER = "FOUNDER";

    /** Право сооснователя — с ним приходит знак основателя ({@code EarlyBirdService}). */
    public static final String CO_FOUNDER = "CO_FOUNDER";

    /** Виды прав, которые и есть ступени. */
    private static final Set<String> TIER_KINDS = java.util.Arrays.stream(AccessTier.values())
            .filter(AccessTier::granted).map(Enum::name).collect(java.util.stream.Collectors.toSet());

    public static final String SOURCE_ADMIN = "ADMIN";
    public static final String SOURCE_PURCHASE = "PURCHASE";

    private final AccountEntitlementRepository entitlements;
    private final AccountRepository accounts;
    private final AccountService accountService;

    public EntitlementService(AccountEntitlementRepository entitlements, AccountRepository accounts,
                              AccountService accountService) {
        this.entitlements = entitlements;
        this.accounts = accounts;
        this.accountService = accountService;
    }

    /** Есть ли у записи право этого вида сейчас. */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public Boolean has(UUID accountId, String kind) {
        OffsetDateTime now = OffsetDateTime.now();
        return entitlements.findAllByAccountIdOrderByStartsAtDesc(accountId).stream()
                .anyMatch(row -> row.getKind().equals(kind) && row.activeAt(now));
    }

    /** Права записи со всей историей — администратору. */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public List<EntitlementDto> list(String adminToken, UUID accountId) {
        accountService.requireAdmin(adminToken);
        OffsetDateTime now = OffsetDateTime.now();
        return entitlements.findAllByAccountIdOrderByStartsAtDesc(accountId).stream()
                .map(row -> dto(row, now))
                .toList();
    }

    /** Выдать право руками — для тестов, наград турниров и спорных возвратов. */
    @Transactional("historyTransactionManager")
    public EntitlementDto grant(String adminToken, UUID accountId, String kind, Integer days, String note) {
        accountService.requireAdmin(adminToken);
        if (!KINDS.contains(kind)) {
            throw new BadRequestException("entitlement.kind", kind);
        }
        accounts.findById(accountId).orElseThrow(() -> new NotFoundException("auth.accountNotFound", accountId));
        requireSeat(accountId, kind);
        // Начало — с точностью до секунды НАЗАД (13.10.2026, трек техдолга, пункт 30): база хранит
        // время, округлённое до микросекунд, и право, выданное ровно «сейчас», при чтении следующим
        // же запросом бывало «в будущем» на доли миллисекунды — запись его не видела.
        OffsetDateTime now = OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        AccountEntitlementEntity row = new AccountEntitlementEntity();
        row.setAccountId(accountId);
        row.setKind(kind);
        row.setSource(SOURCE_ADMIN);
        row.setStartsAt(now);
        row.setEndsAt(days == null ? null : now.plusDays(days));
        row.setNote(note == null || note.isBlank() ? null : note.strip());
        entitlements.save(row);
        log.info("Записи {} выдано право {} руками{}", accountId, kind, days == null ? "" : " на " + days + " дн.");
        return dto(row, now);
    }

    /**
     * Назначить ступень руками — ролевая модель (25.10.2026): прочие действующие права-ступени записи отзываются,
     * выдаётся навсегда новая; «Новичок» — только отзыв. Строки не стираются: история прав остаётся.
     */
    @Transactional("historyTransactionManager")
    public AccountSummaryDto setTier(String adminToken, UUID accountId, AccessTier tier) {
        accountService.requireAdmin(adminToken);
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new NotFoundException("auth.accountNotFound", accountId));
        if (tier == AccessTier.GUEST || account.getRole() == AccountRole.GUEST
                || account.getRole() == AccountRole.ADMIN) {
            // Гостя сперва регистрируют; администратор — отец-основатель по роли, и право ему ничего не прибавит.
            throw new ConflictException("entitlement.tierNotAssignable");
        }
        if (tier.granted()) {
            requireSeat(accountId, tier.name());
        }
        OffsetDateTime now = OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        boolean has = false;
        for (AccountEntitlementEntity row : entitlements.findAllByAccountIdOrderByStartsAtDesc(accountId)) {
            if (!row.activeAt(now) || !TIER_KINDS.contains(row.getKind())) {
                continue;
            }
            if (row.getKind().equals(tier.name()) && row.getEndsAt() == null) {
                has = true;
                continue;
            }
            row.setRevokedAt(now);
            entitlements.save(row);
        }
        if (tier.granted() && !has) {
            AccountEntitlementEntity row = new AccountEntitlementEntity();
            row.setAccountId(accountId);
            row.setKind(tier.name());
            row.setSource(SOURCE_ADMIN);
            row.setStartsAt(now);
            entitlements.save(row);
        }
        entitlements.flush();
        log.info("Записи {} назначена ступень {}", account.getLogin(), tier);
        return accountService.summary(account);
    }

    /** Ступени со счётом мест — занято и всего, для списка записей администратора. */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public List<TierSeatsDto> seats(String adminToken) {
        accountService.requireAdmin(adminToken);
        List<TierSeatsDto> result = new java.util.ArrayList<>();
        for (AccessTier tier : AccessTier.values()) {
            if (tier.granted()) {
                result.add(new TierSeatsDto(tier.name(), taken(tier.name(), null), tier.seats()));
            }
        }
        return result;
    }

    /**
     * Места ступени (сто сооснователей, десять альфа-тестеров) — считаются записи с действующим правом, кроме
     * той, кому выдают: продление своего места места не занимает.
     */
    private void requireSeat(UUID accountId, String kind) {
        AccessTier tier = TIER_KINDS.contains(kind) ? AccessTier.valueOf(kind) : null;
        if (tier == null || tier.seats() == null) {
            return;
        }
        if (taken(kind, accountId) >= tier.seats()) {
            throw new ConflictException("entitlement.seatsFull", tier.seats());
        }
    }

    private int taken(String kind, UUID except) {
        OffsetDateTime now = OffsetDateTime.now();
        return (int) entitlements.findAllByKind(kind).stream()
                .filter(row -> row.activeAt(now))
                .map(AccountEntitlementEntity::getAccountId)
                .filter(id -> !id.equals(except))
                .distinct()
                .count();
    }

    /** Отозвать право: строка остаётся, отмечается миг отзыва. */
    @Transactional("historyTransactionManager")
    public EntitlementDto revoke(String adminToken, UUID entitlementId) {
        accountService.requireAdmin(adminToken);
        AccountEntitlementEntity row = entitlements.findById(entitlementId)
                .orElseThrow(() -> new NotFoundException("entitlement.notFound", entitlementId));
        if (row.getRevokedAt() == null) {
            row.setRevokedAt(OffsetDateTime.now());
            entitlements.save(row);
            log.info("Право {} записи {} отозвано", row.getKind(), row.getAccountId());
        }
        return dto(row, OffsetDateTime.now());
    }

    private EntitlementDto dto(AccountEntitlementEntity row, OffsetDateTime now) {
        return new EntitlementDto(row.getId(), row.getKind(), row.getSource(), row.getStartsAt(),
                row.getEndsAt(), row.getPaymentId(), row.getRevokedAt(), row.getNote(), row.activeAt(now));
    }
}
