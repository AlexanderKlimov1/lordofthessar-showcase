package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.enums.AccountRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Учётные записи игроков — п. 3.1. */
public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {

    /**
     * Запись по логину без оглядки на регистр: «Admin» и «admin» — один и тот же человек,
     * и заводить их двоих нельзя.
     */
    Optional<AccountEntity> findByLoginIgnoreCase(String login);

    Optional<AccountEntity> findByEmailIgnoreCase(String email);

    /** Запись по ссылке из письма — п. 3.1. */
    Optional<AccountEntity> findByConfirmToken(String confirmToken);

    /** Отписка от писем о ходе ключом из письма — field-backlog, пункт 22. */
    Optional<AccountEntity> findByNotifyToken(String notifyToken);

    /** Запись по ссылке сброса пароля — backlog-promo, пункт 45. */
    Optional<AccountEntity> findByResetToken(String resetToken);

    Boolean existsByRole(AccountRole role);

    /** Неподтверждённые регистрации старше срока — уборка по политике конфиденциальности. */
    List<AccountEntity> findAllByRoleAndConfirmedFalseAndCreatedAtBefore(AccountRole role, OffsetDateTime before);

    /**
     * Гостевые записи, в которые больше не войти: ключ гостя — только пропуск, и когда все его
     * пропуска истекли, запись не откроет никто, включая самого гостя. Хранить её дальше —
     * хранить данные ни для кого. Срок {@code before} — запас для свежих записей.
     */
    @org.springframework.data.jpa.repository.Query("""
            SELECT a FROM AccountEntity a WHERE a.role = :role AND a.createdAt < :before
              AND NOT EXISTS (SELECT s.token FROM AccountSessionEntity s
                              WHERE s.accountId = a.id AND s.expiresAt > :now)""")
    List<AccountEntity> findLockedOut(AccountRole role, OffsetDateTime before, OffsetDateTime now);

    /** Онлайн соцблока по базе (22.12.2026): кому пульс сбрасывался позже названного. */
    List<AccountEntity> findAllByLastSeenAfter(OffsetDateTime after);
}
